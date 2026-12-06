package com.xstreaming.input

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sqrt

/** Same cases as physical-input/model/__tests__/gamepadMapper.test.ts. */
class KeyMouseGamepadMapperTest {
    private class FakeScheduler : KeyMouseGamepadMapper.Scheduler {
        val tasks = ArrayList<Pair<Long, () -> Unit>>()
        override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit {
            val entry = delayMs to task
            tasks += entry
            return { tasks.remove(entry) }
        }

        fun runAll() {
            val pending = tasks.toList()
            tasks.clear()
            pending.forEach { it.second() }
        }
    }

    private class Recorder : KeyMouseGamepadMapper.Sink {
        val events = ArrayList<String>()
        val sticks = ArrayList<Pair<Float, Float>>()
        override fun press(control: GamepadControl) {
            events += "+" + GamepadMapping.nameOf(control)
        }

        override fun release(control: GamepadControl) {
            events += "-" + GamepadMapping.nameOf(control)
        }

        override fun moveLeftStick(x: Float, y: Float) {
            sticks += x to y
        }
    }

    private val sqrt12 = (1.0 / sqrt(2.0)).toFloat()
    private val scheduler = FakeScheduler()
    private val sink = Recorder()
    private val mapper = KeyMouseGamepadMapper(sink, scheduler = scheduler)

    private fun assertStick(x: Float, y: Float) {
        val (ax, ay) = sink.sticks.last()
        assertEquals(x, ax, 1e-5f)
        assertEquals(y, ay, 1e-5f)
    }

    @Test
    fun wasdDrivesTheLeftStickWithNormalizedDiagonals() {
        mapper.key(KEY_W, true)
        assertStick(0f, -1f)
        mapper.key(KEY_A, true)
        assertStick(-sqrt12, -sqrt12)
        mapper.key(KEY_W, false)
        assertStick(-1f, 0f)
        mapper.key(KEY_S, true)
        assertStick(-sqrt12, sqrt12)
        mapper.key(KEY_S, false)
        mapper.key(KEY_A, false)
        assertStick(0f, 0f)
    }

    @Test
    fun pressesAndReleasesMappedKeysOnce() {
        mapper.key(KEY_SPACE, true)
        mapper.key(KEY_SPACE, true)
        mapper.key(KEY_SPACE, false)
        mapper.key(KEY_SPACE, false)
        assertEquals(listOf("+A", "-A"), sink.events)
    }

    @Test
    fun ignoresUnmappedKeys() {
        mapper.key(30, true)
        assertEquals(emptyList<String>(), sink.events)
        assertEquals(0, sink.sticks.size)
    }

    @Test
    fun sharedButtonStaysDownUntilEveryInputIsReleased() {
        mapper.key(KEY_C, true)
        mapper.key(KEY_CTRL, true)
        mapper.key(KEY_C, false)
        assertEquals(listOf("+B"), sink.events)
        mapper.key(KEY_CTRL, false)
        assertEquals(listOf("+B", "-B"), sink.events)
    }

    @Test
    fun mouseButtonsMapToTriggers() {
        mapper.mouseButton(0, true)
        mapper.mouseButton(2, true)
        mapper.mouseButton(0, false)
        mapper.mouseButton(2, false)
        assertEquals(listOf("+RightTrigger", "+LeftTrigger", "-RightTrigger", "-LeftTrigger"), sink.events)
    }

    @Test
    fun wheelNotchTapsAShoulder() {
        mapper.wheel(0f, 1f)
        mapper.wheel(0f, -1f)
        assertEquals(listOf("+LeftShoulder", "+RightShoulder"), sink.events)
        assertEquals(KeyMouseGamepadMapper.WHEEL_TAP_MS, scheduler.tasks.first().first)
        scheduler.runAll()
        assertEquals(listOf("+LeftShoulder", "+RightShoulder", "-LeftShoulder", "-RightShoulder"), sink.events)
    }

    @Test
    fun releaseAllReleasesEverythingAndRecentres() {
        mapper.key(KEY_W, true)
        mapper.key(KEY_SPACE, true)
        mapper.mouseButton(0, true)
        mapper.releaseAll()
        assertEquals(listOf("+A", "+RightTrigger", "-A", "-RightTrigger"), sink.events)
        assertStick(0f, 0f)
        mapper.key(KEY_SPACE, false)
        assertEquals(4, sink.events.size)
    }

    @Test
    fun releaseAllCancelsPendingWheelTaps() {
        mapper.wheel(0f, 1f)
        mapper.releaseAll()
        assertEquals(0, scheduler.tasks.size)
        assertEquals(listOf("+LeftShoulder", "-LeftShoulder"), sink.events)
    }

    @Test
    fun customBindingsAreUsedIncludingForTheStick() {
        val custom = KeyMouseBindings(
            keys = mapOf(
                KEY_UP to KeyBindingTarget.Stick(StickDirection.UP),
                KEY_SPACE to KeyBindingTarget.Button(GamepadControl.Y),
            ),
            mouse = mapOf(2 to GamepadControl.A),
        )
        val m = KeyMouseGamepadMapper(sink, custom, scheduler)
        m.key(KEY_UP, true)
        assertStick(0f, -1f)
        m.key(KEY_UP, false)
        m.key(KEY_W, true)
        assertEquals(emptyList<String>(), sink.events)
        m.key(KEY_SPACE, true)
        m.mouseButton(2, true)
        m.mouseButton(0, true)
        assertEquals(listOf("+Y", "+A"), sink.events)
    }

    private companion object {
        const val KEY_W = 51
        const val KEY_A = 29
        const val KEY_S = 47
        const val KEY_C = 31
        const val KEY_CTRL = 113
        const val KEY_SPACE = 62
        const val KEY_UP = 19
    }
}
