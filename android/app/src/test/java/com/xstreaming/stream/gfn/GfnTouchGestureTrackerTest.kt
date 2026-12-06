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

// Same cases as features/gfn-session/lib/__tests__/touchGesture.test.ts.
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
    fun singleFingerCommitsAfterWindowThenMovesLive() {
        tracker.handleEvents(listOf(down(1, 0.2f, 0.3f)))
        assertTrue(calls.log.isEmpty())
        timer.advance(60)
        assertEquals(listOf("move 0.2 0.3 true", "down $MOUSE_LEFT"), calls.log)
        tracker.handleEvents(listOf(move(1, 0.25f, 0.35f)))
        assertEquals("move 0.25 0.35 false", calls.last("move"))
        tracker.handleEvents(listOf(up(1, 0.3f, 0.4f)))
        assertEquals("move 0.3 0.4 true", calls.last("move"))
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
    }

    @Test
    fun fastTapCommitsOnRelease() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), up(1, 0.5f, 0.5f)))
        assertEquals("down $MOUSE_LEFT", calls.last("down"))
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
        timer.advance(60)
        assertEquals(1, calls.count("down"))
    }

    @Test
    fun secondFingerInsideWindowSuppressesLeftClick() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), down(2, 0.5f, 0.6f)))
        timer.advance(60)
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun twoFingerTapIsRightClickAtFirstFinger() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), down(2, 0.5f, 0.6f), up(1, 0.5f, 0.5f), up(2, 0.5f, 0.6f)))
        assertEquals(listOf("move 0.5 0.5 true", "down $MOUSE_RIGHT", "up $MOUSE_RIGHT"), calls.log)
    }

    @Test
    fun twoFingerDragScrollsInsteadOfRightClick() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f), down(2, 0.5f, 0.6f), move(1, 0.5f, 0.4f), move(2, 0.5f, 0.5f)))
        val wheel = calls.last("wheel")
        assertTrue(wheel != null)
        assertNotEquals("wheel 0", wheel)
        tracker.handleEvents(listOf(up(1, 0.5f, 0.4f), up(2, 0.5f, 0.5f)))
        assertFalse(calls.log.contains("down $MOUSE_RIGHT"))
    }

    @Test
    fun laterSecondFingerSwitchesToRightButton() {
        tracker.handleEvents(listOf(down(1, 0.2f, 0.3f)))
        timer.advance(60)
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
        tracker.handleEvents(listOf(down(1, 0.2f, 0.3f)))
        timer.advance(60)
        tracker.handleEvents(listOf(down(2, 0.9f, 0.1f)))
        assertEquals("down $MOUSE_RIGHT", calls.last("down"))
        tracker.handleEvents(listOf(up(2, 0.9f, 0.1f)))
        assertEquals("up $MOUSE_RIGHT", calls.last("up"))
        assertEquals("down $MOUSE_LEFT", calls.last("down"))
        tracker.handleEvents(listOf(up(1, 0.2f, 0.3f)))
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
    }

    @Test
    fun ignoresUntrackedPointerMove() {
        tracker.handleEvents(listOf(move(9, 0.1f, 0.1f)))
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun disposeReleasesCommittedButtonOnly() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f)))
        timer.advance(60)
        tracker.dispose()
        assertEquals("up $MOUSE_LEFT", calls.last("up"))
        calls.log.clear()
        GfnTouchGestureTracker(calls, timer).dispose()
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun disposeReleasesRightButtonAfterModifier() {
        tracker.handleEvents(listOf(down(1, 0.5f, 0.5f)))
        timer.advance(60)
        tracker.handleEvents(listOf(down(2, 0.9f, 0.1f)))
        tracker.dispose()
        assertEquals("up $MOUSE_RIGHT", calls.last("up"))
    }
}
