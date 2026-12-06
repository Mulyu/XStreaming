package com.xstreaming.stream.ui

import com.xstreaming.input.PointerInput
import com.xstreaming.stream.TouchAction
import com.xstreaming.stream.TouchPointerEvent
import kotlin.math.abs
import kotlin.math.sqrt

/** DOM MouseEvent.buttons bits, as [PointerInput.buttons] carries them. */
object MouseButtonBits {
    const val LEFT = 1
    const val RIGHT = 2
    const val MIDDLE = 4
    const val BACK = 8
    const val FORWARD = 16
}

/** One finger on screen: Android pointer id and position (px, or dp for [MouseTrackpad]). */
data class TouchPoint(val id: Int, val x: Float, val y: Float)

/**
 * Port of entities/gfn-input/ui/MouseTrackpadZone: touch gestures as a
 * laptop trackpad for GFN's mouse. One finger moves the cursor
 * ([sensitivity] x the finger delta), a quick still tap clicks, a finger
 * held still for [HOLD_TO_DRAG_MS] presses the left button until it lifts,
 * a two-finger tap right-clicks and a two-finger vertical drag scrolls.
 *
 * Feed it the fingers on every touch event, positions in dp as RN's
 * pageX/pageY were (so the speed and the tap slop don't scale with screen
 * density); it returns what to send. Call
 * [onHoldTimeout] [HOLD_TO_DRAG_MS] after [onDown] (it checks the time itself).
 */
class MouseTrackpad(var sensitivity: Float = 1.4f) {
    private var buttons = 0
    private var lastPoint: TouchPoint? = null
    private var lastTwoFingerY: Float? = null
    private var startX = 0f
    private var startY = 0f
    private var startMs = -1L
    private var moved = false
    private var everTwoFinger = false
    private var leftHeld = false

    val gestureActive: Boolean get() = startMs >= 0

    fun onDown(points: List<TouchPoint>, nowMs: Long): List<PointerInput> {
        val primary = points.firstOrNull() ?: return emptyList()
        lastPoint = primary
        startX = primary.x
        startY = primary.y
        startMs = nowMs
        moved = false
        everTwoFinger = points.size >= 2
        lastTwoFingerY = if (points.size >= 2) (points[0].y + points[1].y) / 2f else null
        return emptyList()
    }

    /** A finger was added, lifted (others remain) or moved. */
    fun onMove(points: List<TouchPoint>): List<PointerInput> {
        if (!gestureActive) return emptyList()
        if (points.size >= 2) {
            everTwoFinger = true
            val avgY = (points[0].y + points[1].y) / 2f
            val out = ArrayList<PointerInput>(1)
            lastTwoFingerY?.let { last ->
                val dy = avgY - last
                if (abs(dy) > 0.5f) {
                    out += PointerInput(buttons = buttons, wheel = dy)
                    moved = true
                }
            }
            lastTwoFingerY = avgY
            lastPoint = points[0]
            return out
        }
        lastTwoFingerY = null
        val primary = points.firstOrNull() ?: return emptyList()
        val last = lastPoint
        lastPoint = primary
        // The finger that stayed after a two-finger gesture may not be the
        // one tracked: start again from where it is instead of jumping.
        if (last == null || last.id != primary.id) return emptyList()
        val dx = primary.x - last.x
        val dy = primary.y - last.y
        if (!moved) {
            val tx = primary.x - startX
            val ty = primary.y - startY
            if (sqrt(tx * tx + ty * ty) > MOVE_CANCEL_DISTANCE_DP) moved = true
        }
        return if (dx != 0f || dy != 0f) {
            listOf(PointerInput(dx = dx * sensitivity, dy = dy * sensitivity, buttons = buttons))
        } else {
            emptyList()
        }
    }

    /** The hold-to-drag timer: presses the left button if the finger stayed put. */
    fun onHoldTimeout(nowMs: Long, fingers: Int): List<PointerInput> {
        if (!gestureActive || moved || leftHeld || everTwoFinger || fingers != 1) return emptyList()
        if (nowMs - startMs < HOLD_TO_DRAG_MS) return emptyList()
        leftHeld = true
        buttons = buttons or MouseButtonBits.LEFT
        return listOf(PointerInput(buttons = buttons))
    }

    /** The last finger lifted. */
    fun onUp(nowMs: Long): List<PointerInput> {
        if (!gestureActive) return emptyList()
        val out = ArrayList<PointerInput>(2)
        if (leftHeld) {
            leftHeld = false
            buttons = buttons and MouseButtonBits.LEFT.inv()
            out += PointerInput(buttons = buttons)
        } else if (!moved && nowMs - startMs <= TAP_MAX_DURATION_MS) {
            val bit = if (everTwoFinger) MouseButtonBits.RIGHT else MouseButtonBits.LEFT
            out += PointerInput(buttons = buttons or bit)
            out += PointerInput(buttons = buttons)
        }
        reset()
        return out
    }

    /** Gesture cancelled or trackpad switched off: never leave a button down. */
    fun cancel(): List<PointerInput> {
        val out = if (leftHeld || buttons != 0) listOf(PointerInput(buttons = 0)) else emptyList()
        leftHeld = false
        buttons = 0
        reset()
        return out
    }

    private fun reset() {
        lastPoint = null
        lastTwoFingerY = null
        startMs = -1L
        moved = false
        everTwoFinger = false
    }

    companion object {
        const val MOVE_CANCEL_DISTANCE_DP = 10f
        const val TAP_MAX_DURATION_MS = 250L
        const val HOLD_TO_DRAG_MS = 350L
    }
}

/**
 * Port of NativeTouchOverlay: fingers over the picture become absolute
 * touches, normalised to the picture's rect. A finger only counts if it
 * lands on the picture; once down it is followed (clamped) until it lifts.
 */
class NativeTouchTracker {
    var rect: VideoRect = VideoRect(0f, 0f, 1f, 1f)
    private val active = LinkedHashSet<Int>()

    /** A finger [id] went down at [point]. */
    fun onPointerDown(point: TouchPoint): List<TouchPointerEvent> {
        if (!rect.contains(point.x, point.y)) return emptyList()
        active += point.id
        return listOf(event(TouchAction.DOWN, point))
    }

    fun onMove(points: List<TouchPoint>): List<TouchPointerEvent> =
        points.filter { it.id in active }.map { event(TouchAction.MOVE, it) }

    /** A finger [point] lifted. */
    fun onPointerUp(point: TouchPoint): List<TouchPointerEvent> {
        if (!active.remove(point.id)) return emptyList()
        return listOf(event(TouchAction.UP, point))
    }

    /** Lift every finger still down (cancel, mode switched off, screen left). */
    fun cancel(lastKnown: List<TouchPoint> = emptyList()): List<TouchPointerEvent> {
        if (active.isEmpty()) return emptyList()
        val byId = lastKnown.associateBy { it.id }
        val out = active.map { id ->
            event(TouchAction.UP, byId[id] ?: TouchPoint(id, rect.x + rect.width / 2f, rect.y + rect.height / 2f))
        }
        active.clear()
        return out
    }

    private fun event(action: TouchAction, point: TouchPoint): TouchPointerEvent {
        val (x, y) = normalizeInRect(rect, point.x, point.y)
        return TouchPointerEvent(action, point.id, x, y)
    }
}
