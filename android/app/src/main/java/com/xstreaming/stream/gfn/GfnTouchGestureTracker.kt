package com.xstreaming.stream.gfn

import com.xstreaming.gfn.MOUSE_LEFT
import com.xstreaming.gfn.MOUSE_RIGHT
import com.xstreaming.stream.TouchAction
import com.xstreaming.stream.TouchPointerEvent
import kotlin.math.abs
import kotlin.math.sqrt

/** Sends what a touch gesture amounts to. x/y are 0..1 of the video viewport. */
interface GfnTouchGestureCallbacks {
    fun moveCursor(x: Float, y: Float, warp: Boolean)
    fun buttonDown(button: Int)
    fun buttonUp(button: Int)
    fun wheel(delta: Int)
}

/** Runs [action] after [delayMs]; the returned handle cancels it. */
fun interface GfnTimer {
    fun schedule(delayMs: Long, action: () -> Unit): () -> Unit
}

/**
 * Turns touches into mouse input on top of GFN's absolute-touch path. Port of
 * features/gfn-session/lib/touchGesture.ts, with the right click moved from a
 * two-finger tap to a long tap.
 *
 * Gestures (every one is anchored to the "primary" finger, the first down):
 *
 * | Gesture                                          | Result                                    |
 * |--------------------------------------------------|-------------------------------------------|
 * | quick tap (lift before [LONG_TAP_MS], no drag)   | left click at the lift position           |
 * | long tap (hold still [LONG_TAP_MS], then lift)   | right click at the finger, sent on hold   |
 * | one finger drag (past [MOVE_SLOP] before the     | left button down at the touch-down point, |
 * | long tap fires)                                  | cursor follows, button up at lift         |
 * | second finger lands while dragging               | switches the held button to right until   |
 * |                                                  | that finger lifts                         |
 * | second finger lands before the primary has moved | two-finger gesture: vertical drag = wheel |
 * | or long-tapped                                   | scroll; a two-finger tap does nothing     |
 *
 * The left button is not pressed at touch-down any more: it waits for the
 * finger to move (or lift), because a press that is already down cannot turn
 * into a right click when the finger stays put. Holding still therefore no
 * longer starts a drag; the finger has to move.
 *
 * Not thread-safe: call [handleEvents] and [dispose] from one thread, and
 * give it a [GfnTimer] that runs actions on that same thread.
 */
class GfnTouchGestureTracker(
    private val callbacks: GfnTouchGestureCallbacks,
    private val timer: GfnTimer,
) {
    private data class Pos(val x: Float, val y: Float)

    /** The primary finger's state; [DRAG] means the left (or modifier right) button is down. */
    private enum class Phase { IDLE, PENDING, DRAG, LONG }

    private val order = ArrayList<Int>()
    private val positions = HashMap<Int, Pos>()
    private var primaryId: Int? = null
    private var phase = Phase.IDLE
    private var downPos: Pos? = null
    private var cancelPrimaryTimer: (() -> Unit)? = null
    private var activeButton = MOUSE_LEFT
    private var modifierId: Int? = null
    private var twoFinger = false
    private var twoFingerIds: Pair<Int, Int>? = null
    private var lastTwoFingerAvgY: Float? = null

    fun handleEvents(events: List<TouchPointerEvent>) {
        for (event in events) {
            when (event.action) {
                TouchAction.DOWN -> onDown(event)
                TouchAction.MOVE -> onMove(event)
                TouchAction.UP -> onUp(event)
            }
        }
    }

    private fun clearPrimaryTimer() {
        cancelPrimaryTimer?.invoke()
        cancelPrimaryTimer = null
    }

    private fun onDown(event: TouchPointerEvent) {
        positions[event.pointerId] = Pos(event.x, event.y)
        order.add(event.pointerId)

        if (order.size == 1) {
            primaryId = event.pointerId
            phase = Phase.PENDING
            downPos = Pos(event.x, event.y)
            activeButton = MOUSE_LEFT
            cancelPrimaryTimer = timer.schedule(LONG_TAP_MS) { onLongTap() }
            return
        }

        if (order.size == 2 && phase == Phase.PENDING) {
            // A second finger before the primary moved or long-tapped: a
            // two-finger gesture. The primary never warps the cursor or
            // presses a button.
            clearPrimaryTimer()
            twoFinger = true
            val ids = order[0] to order[1]
            twoFingerIds = ids
            lastTwoFingerAvgY = averageTwoFingerY()
            return
        }

        if (order.size == 2 && phase == Phase.DRAG && modifierId == null) {
            // A later second finger while dragging: right-button modifier.
            modifierId = event.pointerId
            callbacks.buttonUp(activeButton)
            activeButton = MOUSE_RIGHT
            callbacks.buttonDown(activeButton)
        }
        // A third+ finger is out of scope.
    }

    private fun onMove(event: TouchPointerEvent) {
        if (!positions.containsKey(event.pointerId)) return
        positions[event.pointerId] = Pos(event.x, event.y)

        val ids = twoFingerIds
        if (twoFinger && ids != null && (ids.first == event.pointerId || ids.second == event.pointerId)) {
            val avgY = averageTwoFingerY()
            val last = lastTwoFingerAvgY
            if (avgY != null && last != null) {
                val delta = (avgY - last) * NORMALIZED_WHEEL_SCALE
                if (abs(delta) > SCROLL_MOVE_THRESHOLD) {
                    callbacks.wheel(Math.round(delta))
                }
            }
            lastTwoFingerAvgY = avgY
            return
        }

        if (event.pointerId != primaryId) return
        when (phase) {
            Phase.PENDING -> {
                val start = downPos ?: return
                if (distance(start, Pos(event.x, event.y)) > MOVE_SLOP) {
                    // The finger left the slop circle before the long tap: a
                    // drag. Press the left button where the finger went down.
                    clearPrimaryTimer()
                    pressPrimary(start)
                    callbacks.moveCursor(event.x, event.y, false)
                }
            }
            Phase.DRAG -> callbacks.moveCursor(event.x, event.y, false)
            else -> Unit
        }
    }

    private fun onUp(event: TouchPointerEvent) {
        val wasPrimary = event.pointerId == primaryId
        val wasModifier = event.pointerId == modifierId
        val ids = twoFingerIds
        val wasTwoFingerPointer = ids != null && (ids.first == event.pointerId || ids.second == event.pointerId)

        positions.remove(event.pointerId)
        order.remove(event.pointerId)

        if (wasModifier) {
            releaseModifier()
        }

        if (wasPrimary) {
            if (phase == Phase.PENDING && !twoFinger) {
                // A quick tap: left click at the up position.
                clearPrimaryTimer()
                pressPrimary(Pos(event.x, event.y))
            }
            if (phase == Phase.DRAG) {
                callbacks.moveCursor(event.x, event.y, true)
                callbacks.buttonUp(activeButton)
            }
            primaryId = null
            phase = Phase.IDLE
            downPos = null
            modifierId = null
            activeButton = MOUSE_LEFT
            clearPrimaryTimer()
        }

        if (wasTwoFingerPointer && ids != null) {
            val otherStillDown = listOf(ids.first, ids.second)
                .any { it != event.pointerId && positions.containsKey(it) }
            if (!otherStillDown) {
                twoFinger = false
                twoFingerIds = null
                lastTwoFingerAvgY = null
            }
        }

        if (order.isEmpty()) {
            reset()
        }
    }

    /** The finger stayed put for [LONG_TAP_MS]: right click where it is. */
    private fun onLongTap() {
        cancelPrimaryTimer = null
        if (phase != Phase.PENDING || twoFinger) return
        val id = primaryId ?: return
        val pos = positions[id] ?: downPos ?: return
        phase = Phase.LONG
        callbacks.moveCursor(pos.x, pos.y, true)
        callbacks.buttonDown(MOUSE_RIGHT)
        callbacks.buttonUp(MOUSE_RIGHT)
    }

    private fun releaseModifier() {
        if (modifierId == null) return
        modifierId = null
        if (primaryId != null && phase == Phase.DRAG) {
            callbacks.buttonUp(activeButton)
            activeButton = MOUSE_LEFT
            callbacks.buttonDown(activeButton)
        }
    }

    /** Warp to [pos] and press the primary's button; the finger is now dragging (or tapping). */
    private fun pressPrimary(pos: Pos) {
        cancelPrimaryTimer = null
        phase = Phase.DRAG
        callbacks.moveCursor(pos.x, pos.y, true)
        callbacks.buttonDown(activeButton)
    }

    private fun averageTwoFingerY(): Float? {
        val ids = twoFingerIds ?: return null
        val a = positions[ids.first] ?: return null
        val b = positions[ids.second] ?: return null
        return (a.y + b.y) / 2f
    }

    private fun distance(a: Pos, b: Pos): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    private fun reset() {
        clearPrimaryTimer()
        order.clear()
        positions.clear()
        primaryId = null
        phase = Phase.IDLE
        downPos = null
        activeButton = MOUSE_LEFT
        modifierId = null
        twoFinger = false
        twoFingerIds = null
        lastTwoFingerAvgY = null
    }

    /** Clears pending state; releases a held button so it can't stick server-side. */
    fun dispose() {
        if (phase == Phase.DRAG) {
            callbacks.buttonUp(activeButton)
        }
        reset()
    }

    companion object {
        // Normalized two-finger vertical delta is scaled as if the viewport
        // were this many px tall (a tuning constant, as in the RN version).
        const val NORMALIZED_WHEEL_SCALE = 1200f
        const val SCROLL_MOVE_THRESHOLD = 1.5f

        /** Holding one finger still this long is a right click. */
        const val LONG_TAP_MS = 500L

        /**
         * How far (0..1 of the viewport, as the crow flies) the finger may drift and still count as
         * staying put: about 1% of the picture, roughly 10-25 px on a phone.
         */
        const val MOVE_SLOP = 0.012f
    }
}
