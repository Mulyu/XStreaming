package com.xstreaming.stream.ui

import com.xstreaming.gamepad.model.ButtonConfig
import com.xstreaming.gamepad.model.MacroStep
import com.xstreaming.gamepad.model.SwipeConfig
import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualPadModelTest {
    private class FakeTimers : PadTimers {
        private class Entry(val at: Long, val seq: Int, val block: () -> Unit)

        var now = 0L
        private var seq = 0
        private val queue = mutableListOf<Entry>()

        override fun after(delayMs: Long, block: () -> Unit): PadCancellable {
            val entry = Entry(now + delayMs, seq++, block)
            queue.add(entry)
            return PadCancellable { queue.remove(entry) }
        }

        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val next = queue.filter { it.at <= end }.minWithOrNull(compareBy({ it.at }, { it.seq })) ?: break
                queue.remove(next)
                now = next.at
                next.block()
            }
            now = end
        }
    }

    private val timers = FakeTimers()
    private val frames = mutableListOf<GamepadFrame>()
    private val buzzes = mutableListOf<Long>()
    private val pad = VirtualPadEngine(timers, { frames.add(it) }, { buzzes.add(it) })
    private val last: GamepadFrame get() = frames.last()

    private fun pressed(bit: Int) = last.buttons and bit != 0

    @Test
    fun plainButtonPressesAndReleasesAtOnce() {
        pad.pressIn("A")
        assertTrue(pressed(GamepadButtons.A))
        assertTrue(buzzes.isEmpty())
        pad.pressOut("A")
        assertFalse(pressed(GamepadButtons.A))
        pad.vibration = true
        pad.pressIn("B")
        assertEquals(listOf(30L), buzzes)
    }

    @Test
    fun triggersAreAxesAndGateSwipeAim() {
        val gates = mutableListOf<Boolean>()
        pad.onSwipeGate = { gates.add(it) }
        pad.swipe = SwipeConfig(sensitivity = 40, activation = 1)
        pad.pressIn("LeftTrigger")
        assertEquals(1f, last.leftTrigger)
        pad.pressOut("LeftTrigger")
        assertEquals(0f, last.leftTrigger)
        assertEquals(listOf(false, true, false), gates)
    }

    @Test
    fun turboRepeatsWhileHeld() {
        pad.setLayout(listOf(ButtonConfig("A", 0.0, 0.0, turbo = true)))
        pad.pressIn("A")
        assertTrue(pressed(GamepadButtons.A))
        timers.advance(60)
        assertFalse(pressed(GamepadButtons.A))
        timers.advance(60)
        assertTrue(pressed(GamepadButtons.A))
        pad.pressOut("A")
        assertFalse(pressed(GamepadButtons.A))
        val count = frames.size
        timers.advance(500)
        assertEquals(count, frames.size)
    }

    @Test
    fun holdToggleFlipsOnPressOnly() {
        pad.setLayout(listOf(ButtonConfig("X", 0.0, 0.0, holdToggle = true)))
        pad.pressIn("X")
        pad.pressOut("X")
        assertTrue(pressed(GamepadButtons.X))
        pad.pressIn("X")
        assertFalse(pressed(GamepadButtons.X))
    }

    @Test
    fun latchedHoldButtonsAreReportedForTheSkins() {
        val seen = mutableListOf<Set<String>>()
        pad.onLatched = { seen.add(it) }
        pad.setLayout(
            listOf(
                ButtonConfig("X", 0.0, 0.0, holdToggle = true),
                ButtonConfig("LeftTrigger", 0.0, 0.0, holdToggle = true),
                ButtonConfig("A", 0.0, 0.0),
            ),
        )
        pad.pressIn("X")
        pad.pressOut("X")
        assertEquals(setOf("X"), seen.last())
        pad.pressIn("LeftTrigger")
        assertEquals(setOf("X", "LeftTrigger"), seen.last())
        // A plain button never counts as latched.
        pad.pressIn("A")
        assertEquals(setOf("X", "LeftTrigger"), seen.last())
        pad.pressIn("X")
        assertEquals(setOf("LeftTrigger"), seen.last())
    }

    @Test
    fun leftThumbLetsGoAfterAShortDelay() {
        pad.pressIn("LeftThumb")
        pad.pressOut("LeftThumb")
        assertTrue(pressed(GamepadButtons.LEFT_THUMB))
        timers.advance(50)
        assertFalse(pressed(GamepadButtons.LEFT_THUMB))
    }

    @Test
    fun oneShotMacroPlaysItsSteps() {
        val steps = listOf(
            MacroStep(buttons = listOf("A"), durationMs = 80, waitAfterMs = 20),
            MacroStep(type = MacroStep.TYPE_STICK, stick = "right", x = 1.0, y = 0.0, durationMs = 100),
        )
        pad.setLayout(listOf(ButtonConfig("Macro1", 0.0, 0.0, macroSteps = steps)))
        pad.pressIn("Macro1")
        assertTrue(frames.isEmpty())
        timers.advance(0)
        assertTrue(pressed(GamepadButtons.A))
        timers.advance(80)
        assertFalse(pressed(GamepadButtons.A))
        timers.advance(20)
        assertEquals(1f, last.rightX)
        timers.advance(100)
        assertEquals(0f, last.rightX)
    }

    @Test
    fun loopMacroTogglesAndReportsItsRing() {
        val looping = mutableListOf<Set<String>>()
        pad.onLooping = { looping.add(it) }
        val steps = listOf(MacroStep(buttons = listOf("B"), durationMs = 50))
        pad.setLayout(
            listOf(ButtonConfig("Macro2", 0.0, 0.0, macroSteps = steps, macroLoopEnabled = true, macroLoopIntervalMs = 100)),
        )
        pad.pressIn("Macro2")
        pad.pressOut("Macro2")
        timers.advance(0)
        assertTrue(pressed(GamepadButtons.B))
        timers.advance(50)
        assertFalse(pressed(GamepadButtons.B))
        timers.advance(100)
        assertTrue(pressed(GamepadButtons.B))
        pad.pressIn("Macro2")
        assertFalse(pressed(GamepadButtons.B))
        assertEquals(listOf(setOf("Macro2"), emptySet<String>()), looping)
    }

    @Test
    fun turboMacroStopsOnRelease() {
        val steps = listOf(MacroStep(buttons = listOf("Y"), durationMs = 40))
        pad.setLayout(listOf(ButtonConfig("Macro3", 0.0, 0.0, macroSteps = steps, turbo = true)))
        pad.pressIn("Macro3")
        timers.advance(0)
        timers.advance(45)
        assertTrue(pressed(GamepadButtons.Y))
        pad.pressOut("Macro3")
        assertFalse(pressed(GamepadButtons.Y))
        val count = frames.size
        timers.advance(1_000)
        assertEquals(count, frames.size)
    }

    @Test
    fun sticksRoundToTwoDecimals() {
        pad.stick(right = false, x = 0.123f, y = -0.456f)
        assertEquals(0.12f, last.leftX)
        assertEquals(-0.46f, last.leftY)
        pad.stickPress(right = true, pressed = true)
        assertTrue(pressed(GamepadButtons.RIGHT_THUMB))
        pad.stickPress(right = true, pressed = false)
        assertFalse(pressed(GamepadButtons.RIGHT_THUMB))
    }

    @Test
    fun swipeAimShapesAndRecentres() {
        pad.swipe = SwipeConfig(sensitivity = 40)
        pad.swipeMove(2f, 0f)
        assertEquals(0.36f, last.rightX, 1e-4f)
        assertEquals(0f, last.rightY)
        pad.swipeMove(0f, 2f)
        assertEquals(-0.36f, last.rightY, 1e-4f)
        timers.advance(60)
        assertEquals(0f, last.rightY)
        pad.swipe = SwipeConfig(sensitivity = 40, activation = 2)
        val count = frames.size
        pad.swipeMove(5f, 5f)
        assertEquals(count, frames.size)
    }

    @Test
    fun resetLetsGoOfEverything() {
        pad.setLayout(listOf(ButtonConfig("A", 0.0, 0.0, turbo = true)))
        pad.pressIn("A")
        pad.pressIn("LeftTrigger")
        pad.stick(right = true, x = 1f, y = 1f)
        pad.reset()
        assertEquals(GamepadFrame(index = 0), last)
        val count = frames.size
        timers.advance(1_000)
        assertEquals(count, frames.size)
    }

    @Test
    fun mergeTakesEitherButtonAndStrongerAxis() {
        val physical = GamepadFrame(buttons = GamepadButtons.A, leftX = 0.3f, rightTrigger = 0.4f)
        val virtual = GamepadFrame(buttons = GamepadButtons.B, leftX = -0.8f, leftY = 0.2f, rightTrigger = 0.1f)
        val merged = mergeFrames(physical, virtual)
        assertEquals(GamepadButtons.A or GamepadButtons.B, merged.buttons)
        assertEquals(-0.8f, merged.leftX)
        assertEquals(0.2f, merged.leftY)
        assertEquals(0.4f, merged.rightTrigger)
    }

    @Test
    fun stickTrackerBoxNormalises() {
        val tracker = StickTracker(radius = 100f)
        tracker.down(1, 0f, 0f)
        assertNull(tracker.down(2, 5f, 5f))
        val diag = tracker.move(1, 50f, 50f)!!
        assertEquals(0.7071f, diag.x, 1e-3f)
        assertEquals(0.7071f, diag.y, 1e-3f)
        assertEquals(0.5f, diag.handleX, 1e-3f)
        val far = tracker.move(1, 0f, -300f)!!
        assertEquals(0f, far.x, 1e-6f)
        assertEquals(-1f, far.y, 1e-6f)
        assertNull(tracker.move(2, 1f, 1f))
        assertTrue(tracker.up(1))
        assertFalse(tracker.active)
    }

    @Test
    fun doubleTapNeedsTwoQuickNearbyTaps() {
        val taps = DoubleTapDetector(touchSlop = 8f, doubleTapSlop = 100f)
        assertFalse(taps.down(10f, 10f, 0))
        taps.up(80, completedDouble = false)
        assertTrue(taps.down(20f, 20f, 200))
        taps.up(260, completedDouble = true)
        // A third tap right after is a fresh first tap.
        assertFalse(taps.down(20f, 20f, 360))
        taps.up(400, completedDouble = false)
        // Too late.
        assertFalse(taps.down(20f, 20f, 800))
        taps.move(60f, 20f)
        taps.up(850, completedDouble = false)
        // The previous touch was a drag, not a tap.
        assertFalse(taps.down(20f, 20f, 900))
    }

    @Test
    fun doubleTapMustLandWithinTheTimeoutOfTheFirstDown() {
        val taps = DoubleTapDetector(touchSlop = 8f, doubleTapSlop = 100f)
        // A 250 ms first tap, then a second down 100 ms after it lifted:
        // 350 ms after the first down, past GestureDetector's 300 ms TAP message.
        assertFalse(taps.down(10f, 10f, 0))
        taps.up(250, completedDouble = false)
        assertFalse(taps.down(10f, 10f, 350))
        taps.up(400, completedDouble = false)
        // Quick taps still count.
        assertFalse(taps.down(10f, 10f, 1_000))
        taps.up(1_050, completedDouble = false)
        assertTrue(taps.down(10f, 10f, 1_150))
    }

    @Test
    fun releaseHeldKeepsToggleLatchesAndLoopsButDropsFingers() {
        val steps = listOf(MacroStep(buttons = listOf("B"), durationMs = 50))
        pad.setLayout(
            listOf(
                ButtonConfig("LeftTrigger", 0.0, 0.0, holdToggle = true),
                ButtonConfig("X", 0.0, 0.0, turbo = true),
                ButtonConfig("Macro2", 0.0, 0.0, macroSteps = steps, macroLoopEnabled = true, macroLoopIntervalMs = 100),
            ),
        )
        pad.pressIn("LeftTrigger")
        pad.pressOut("LeftTrigger")
        pad.pressIn("A")
        pad.pressIn("X")
        pad.stick(right = false, x = 1f, y = 0f)
        pad.pressIn("Macro2")
        pad.pressOut("Macro2")
        timers.advance(0)
        assertTrue(pressed(GamepadButtons.B))

        pad.releaseHeld()
        assertEquals(1f, last.leftTrigger)
        assertTrue(pressed(GamepadButtons.B))
        assertFalse(pressed(GamepadButtons.A))
        assertFalse(pressed(GamepadButtons.X))
        assertEquals(0f, last.leftX)
        // The loop keeps going.
        timers.advance(50)
        assertFalse(pressed(GamepadButtons.B))
        timers.advance(100)
        assertTrue(pressed(GamepadButtons.B))
        // The turbo button's timer is gone.
        val xFrames = frames.size
        timers.advance(10)
        assertEquals(xFrames, frames.size)

        pad.reset()
        assertEquals(0f, last.leftTrigger)
        assertFalse(pressed(GamepadButtons.B))
    }
}
