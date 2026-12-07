package com.xstreaming.stream.gfn

import com.xstreaming.gfn.MOUSE_LEFT
import com.xstreaming.gfn.MOUSE_RIGHT
import com.xstreaming.stream.TouchAction
import com.xstreaming.stream.TouchPointerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Gesture table: see GfnTouchGestureTracker (quick tap = left, long tap = right, drag = left drag,
// two-finger drag = wheel, two-finger tap = nothing).
class GfnTouchGestureTrackerTest {
    private class FakeTimer : GfnTimer {
        private var now = 0L
        private val pending = ArrayList<Pair<Long, () -> Unit>>()

        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            val entry = (now + delayMs) to action
            pending.add(entry)
            return { pending.remove(entry) }
        }

        fun advance(ms: Long) {
            now += ms
            val due = pending.filter { it.first <= now }
            pending.removeAll(due.toSet())
            due.forEach { it.second() }
        }
    }

    private class Calls : GfnTouchGestureCallbacks {
        val log = ArrayList<String>()
        override fun moveCursor(x: Float, y: Float, warp: Boolean) {
            log.add("move $x $y $warp")
        }
        override fun buttonDown(button: Int) {
            log.add("down $button")
        }
        override fun buttonUp(button: Int) {
            log.add("up $button")
        }
        override fun wheel(delta: Int) {
            log.add("wheel $delta")
        }
        fun last(prefix: String) = log.lastOrNull { it.startsWith(prefix) }
        fun count(prefix: String) = log.count { it.startsWith(prefix) }
    }

    private fun down(id: Int, x: Float, y: Float) = TouchPointerEvent(TouchAction.DOWN, id, x, y)
    private fun move(id: Int, x: Float, y: Float) = TouchPointerEvent(TouchAction.MOVE, id, x, y)
    private fun up(id: Int, x: Float, y: Float) = TouchPointerEvent(TouchAction.UP, id, x, y)

    private val timer = FakeTimer()
    private val calls = Calls()
    private val tracker = GfnTouchGestureTracker(calls, timer)

    @Test
    fun quickTapIsALeftClickAtTheLiftPosition() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), up(1, 0.5f, 0.52f)))
        assertEquals(listOf("move 0.5 0.52 true", "down $MOUSE_LEFT", "move 0.5 0.52 true", "up $MOUSE_LEFT"), calls.log)
        timer.advance(1_000)
        assertEquals(1, calls.count("down"))
    }

    @Test
    fun touchDownAloneSendsNothing() {
        tracker.handleEvents(listOf(down(1, 0.2f, 0.3f)))
        timer.advance(GfnTouchGestureTracker.LONG_TAP_MS - 1)
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun longTapIsARightClickAtTheFinger() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f)))
        timer.advance(GfnTouchGestureTracker.LONG_TAP_MS)
        assertEquals(listOf("move 0.5 0.5 true", "down $MOUSE_RIGHT", "up $MOUSE_RIGHT"), calls.log)
        calls.log.clear()
        tracker.handleEvents(listOf(up(1, 0.5f, 0.5f)))
        assertTrue(calls.log.isEmpty())
        timer.advance(1_000)
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun longTapToleratesSmallDriftAndClicksWhereTheFingerIs() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), move(1, 0.505f, 0.505f)))
        assertTrue(calls.log.isEmpty())
        timer.advance(GfnTouchGestureTracker.LONG_TAP_MS)
        assertEquals(listOf("move 0.505 0.505 true", "down $MOUSE_RIGHT", "up $MOUSE_RIGHT"), calls.log)
    }

    @Test
    fun movingAfterALongTapDoesNothingMore() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f)))
        timer.advance(GfnTouchGestureTracker.LONG_TAP_MS)
        calls.log.clear()
        tracker.handleEvents(listOf(move(1, 0.8f, 0.8f), up(1, 0.8f, 0.8f)))
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun dragPressesLeftWhereTheFingerWentDownThenFollows() {
        tracker.handleEvents(listOf(down(1, 0.2f, 0.3f)))
        assertTrue(calls.log.isEmpty())
        tracker.handleEvents(listOf(move(1, 0.25f, 0.35f)))
        assertEquals(listOf("move 0.2 0.3 true", "down $MOUSE_LEFT", "move 0.25 0.35 false"), calls.log)
        tracker.handleEvents(listOf(move(1, 0.3f, 0.4f)))
        assertEquals("move 0.3 0.4 false", calls.last("move"))
        tracker.handleEvents(listOf(up(1, 0.31f, 0.41f)))
        assertEquals("move 0.31 0.41 true", calls.last("move"))
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
        // The pending long tap was cancelled by the drag.
        timer.advance(1_000)
        assertFalse(calls.log.contains("down $MOUSE_RIGHT"))
    }

    @Test
    fun aDragLongerThanTheLongTapStaysADrag() {
        tracker.handleEvents(listOf(down(1, 0.2f, 0.3f), move(1, 0.3f, 0.3f)))
        timer.advance(2_000)
        assertFalse(calls.log.contains("down $MOUSE_RIGHT"))
        tracker.handleEvents(listOf(up(1, 0.3f, 0.3f)))
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
    }

    @Test
    fun aSlowTapThatNeverReachesTheLongTapIsStillLeft() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f)))
        timer.advance(GfnTouchGestureTracker.LONG_TAP_MS - 1)
        tracker.handleEvents(listOf(up(1, 0.5f, 0.5f)))
        assertEquals("down $MOUSE_LEFT", calls.last("down"))
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
        assertEquals(0, calls.count("down $MOUSE_RIGHT"))
    }

    @Test
    fun secondFingerBeforeTheLongTapSuppressesBothClicks() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), down(2, 0.5f, 0.6f)))
        timer.advance(2_000)
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun twoFingerTapDoesNothing() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), down(2, 0.5f, 0.6f), up(1, 0.5f, 0.5f), up(2, 0.5f, 0.6f)))
        assertTrue(calls.log.isEmpty())
        timer.advance(2_000)
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun twoFingerDragScrolls() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), down(2, 0.5f, 0.6f), move(1, 0.5f, 0.4f), move(2, 0.5f, 0.5f)))
        val wheel = calls.last("wheel")
        assertTrue(wheel != null)
        assertNotEquals("wheel 0", wheel)
        tracker.handleEvents(listOf(up(1, 0.5f, 0.4f), up(2, 0.5f, 0.5f)))
        assertEquals(0, calls.count("down"))
        assertEquals(0, calls.count("up"))
    }

    @Test
    fun laterSecondFingerWhileDraggingSwitchesToRightButton() {
        tracker.handleEvents(listOf(down(1, 0.2f, 0.3f), move(1, 0.3f, 0.3f)))
        assertEquals("down $MOUSE_LEFT", calls.last("down"))
        calls.log.clear()
        tracker.handleEvents(listOf(down(2, 0.9f, 0.1f)))
        assertEquals(listOf("up $MOUSE_LEFT", "down $MOUSE_RIGHT"), calls.log)
        tracker.handleEvents(listOf(move(1, 0.4f, 0.5f)))
        assertEquals("move 0.4 0.5 false", calls.last("move"))
        tracker.handleEvents(listOf(up(1, 0.4f, 0.5f)))
        assertEquals("up $MOUSE_RIGHT", calls.last("up"))
    }

    @Test
    fun modifierLiftingFirstRevertsToLeft() {
        tracker.handleEvents(listOf(down(1, 0.2f, 0.3f), move(1, 0.3f, 0.3f)))
        tracker.handleEvents(listOf(down(2, 0.9f, 0.1f)))
        assertEquals("down $MOUSE_RIGHT", calls.last("down"))
        tracker.handleEvents(listOf(up(2, 0.9f, 0.1f)))
        assertEquals("up $MOUSE_RIGHT", calls.last("up"))
        assertEquals("down $MOUSE_LEFT", calls.last("down"))
        tracker.handleEvents(listOf(up(1, 0.3f, 0.3f)))
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
    }

    @Test
    fun ignoresUntrackedPointerMove() {
        tracker.handleEvents(listOf(move(9, 0.1f, 0.1f)))
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun disposeReleasesAHeldButtonOnly() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f)))
        tracker.dispose()
        assertTrue(calls.log.isEmpty())
        timer.advance(2_000)
        assertTrue(calls.log.isEmpty())
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), move(1, 0.7f, 0.5f)))
        tracker.dispose()
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
    }

    @Test
    fun disposeReleasesRightButtonAfterModifier() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), move(1, 0.7f, 0.5f)))
        tracker.handleEvents(listOf(down(2, 0.9f, 0.1f)))
        tracker.dispose()
        assertEquals("up $MOUSE_RIGHT", calls.last("up"))
    }
}
