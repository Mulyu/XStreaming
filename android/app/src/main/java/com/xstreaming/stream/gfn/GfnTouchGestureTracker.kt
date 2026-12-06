package com.xstreaming.stream.gfn

import com.xstreaming.gfn.MOUSE_LEFT
import com.xstreaming.gfn.MOUSE_RIGHT
import com.xstreaming.stream.TouchAction
import com.xstreaming.stream.TouchPointerEvent
import kotlin.math.abs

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
 * Reconstructs trackpad-style two-finger gestures (right-click, scroll,
 * right-drag) on top of GFN's absolute-touch input path. Port of
 * features/gfn-session/lib/touchGesture.ts; see there for the full rationale.
 *
 * Every gesture is anchored to the "primary" finger (the first down). A
 * second finger landing within [TWO_FINGER_WINDOW_MS] makes a two-finger
 * gesture (vertical drag = wheel, tap = right-click); landing later it
 * switches the primary's held button to right for as long as it is down.
 *
 * Not thread-safe: call [handleEvents] and [dispose] from one thread, and
 * give it a [GfnTimer] that runs actions on that same thread.
 */
class GfnTouchGestureTracker(
    private val callbacks: GfnTouchGestureCallbacks,
    private val timer: GfnTimer,
) {
    private data class Pos(val x: Float, val y: Float)

    private val order = ArrayList<Int>()
    private val positions = HashMap<Int, Pos>()
    private var primaryId: Int? = null
    private var primaryCommitted = false
    private var cancelPrimaryTimer: (() -> Unit)? = null
    private var activeButton = MOUSE_LEFT
    private var modifierId: Int? = null
    private var twoFinger = false
    private var twoFingerIds: Pair<Int, Int>? = null
    private var twoFingerMoved = false
    private var lastTwoFingerAvgY: Float? = null
    private var twoFingerPrimaryPos: Pos? = null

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
            primaryCommitted = false
            activeButton = MOUSE_LEFT
            cancelPrimaryTimer = timer.schedule(TWO_FINGER_WINDOW_MS) { commitPrimary(null) }
            return
        }

        if (order.size == 2 && !primaryCommitted) {
            // Fingers landing "together": a two-finger gesture. The primary
            // never warps the cursor or presses the left button.
            clearPrimaryTimer()
            twoFinger = true
            val ids = order[0] to order[1]
            twoFingerIds = ids
            twoFingerMoved = false
            lastTwoFingerAvgY = averageTwoFingerY()
            twoFingerPrimaryPos = positions[ids.first]
            return
        }

        if (order.size == 2 && primaryCommitted && modifierId == null) {
            // A later second finger: right-button modifier.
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
            if (event.pointerId == ids.first) {
                twoFingerPrimaryPos = Pos(event.x, event.y)
            }
            val avgY = averageTwoFingerY()
            val last = lastTwoFingerAvgY
            if (avgY != null && last != null) {
                val delta = (avgY - last) * NORMALIZED_WHEEL_SCALE
                if (abs(delta) > SCROLL_MOVE_THRESHOLD) {
                    callbacks.wheel(Math.round(delta))
                    twoFingerMoved = true
                }
            }
            lastTwoFingerAvgY = avgY
            return
        }

        // Pre-commit moves are not sent; the commit reads the latest position.
        if (event.pointerId == primaryId && primaryCommitted) {
            callbacks.moveCursor(event.x, event.y, false)
        }
    }

    private fun onUp(event: TouchPointerEvent) {
        val wasPrimary = event.pointerId == primaryId
        val wasModifier = event.pointerId == modifierId
        val ids = twoFingerIds
        val wasTwoFingerPointer = ids != null && (ids.first == event.pointerId || ids.second == event.pointerId)

        if (ids != null && event.pointerId == ids.first) {
            twoFingerPrimaryPos = Pos(event.x, event.y)
        }

        positions.remove(event.pointerId)
        order.remove(event.pointerId)

        if (wasModifier) {
            releaseModifier()
        }

        if (wasPrimary) {
            if (cancelPrimaryTimer != null) {
                // A fast tap: commit now, at the up position.
                clearPrimaryTimer()
                commitPrimary(Pos(event.x, event.y))
            }
            if (primaryCommitted) {
                callbacks.moveCursor(event.x, event.y, true)
                callbacks.buttonUp(activeButton)
            }
            primaryId = null
            primaryCommitted = false
            modifierId = null
            activeButton = MOUSE_LEFT
        }

        if (wasTwoFingerPointer && ids != null) {
            val otherStillDown = listOf(ids.first, ids.second)
                .any { it != event.pointerId && positions.containsKey(it) }
            if (!otherStillDown) {
                if (twoFinger && !twoFingerMoved) {
                    // Tap with two fingers: right-click at the first finger.
                    twoFingerPrimaryPos?.let { callbacks.moveCursor(it.x, it.y, true) }
                    callbacks.buttonDown(MOUSE_RIGHT)
                    callbacks.buttonUp(MOUSE_RIGHT)
                }
                twoFinger = false
                twoFingerIds = null
                twoFingerMoved = false
                lastTwoFingerAvgY = null
                twoFingerPrimaryPos = null
            }
        }

        if (order.isEmpty()) {
            reset()
        }
    }

    private fun releaseModifier() {
        if (modifierId == null) return
        modifierId = null
        if (primaryId != null && primaryCommitted) {
            callbacks.buttonUp(activeButton)
            activeButton = MOUSE_LEFT
            callbacks.buttonDown(activeButton)
        }
    }

    private fun commitPrimary(pos: Pos?) {
        cancelPrimaryTimer = null
        val id = primaryId ?: return
        if (twoFinger) return
        val position = pos ?: positions[id] ?: return
        primaryCommitted = true
        callbacks.moveCursor(position.x, position.y, true)
        callbacks.buttonDown(activeButton)
    }

    private fun averageTwoFingerY(): Float? {
        val ids = twoFingerIds ?: return null
        val a = positions[ids.first] ?: return null
        val b = positions[ids.second] ?: return null
        return (a.y + b.y) / 2f
    }

    private fun reset() {
        clearPrimaryTimer()
        order.clear()
        positions.clear()
        primaryId = null
        primaryCommitted = false
        activeButton = MOUSE_LEFT
        modifierId = null
        twoFinger = false
        twoFingerIds = null
        twoFingerMoved = false
        lastTwoFingerAvgY = null
        twoFingerPrimaryPos = null
    }

    /** Clears pending state; releases a held button so it can't stick server-side. */
    fun dispose() {
        if (primaryCommitted) {
            callbacks.buttonUp(activeButton)
        }
        reset()
    }

    companion object {
        // Normalized two-finger vertical delta is scaled as if the viewport
        // were this many px tall (a tuning constant, as in the RN version).
        const val NORMALIZED_WHEEL_SCALE = 1200f
        const val SCROLL_MOVE_THRESHOLD = 1.5f
        const val TWO_FINGER_WINDOW_MS = 60L
    }
}
