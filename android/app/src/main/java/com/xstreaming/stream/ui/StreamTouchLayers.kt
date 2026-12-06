package com.xstreaming.stream.ui

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalDensity
import com.xstreaming.input.PointerInput
import com.xstreaming.stream.TouchPointerEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun MotionEvent.point(index: Int) = TouchPoint(getPointerId(index), getX(index), getY(index))

private fun MotionEvent.points(skipIndex: Int = -1): List<TouchPoint> =
    (0 until pointerCount).filter { it != skipIndex }.map { point(it) }

/**
 * GFN "Native touch": fingers on the picture go to the game as absolute
 * touches (coordinates 0..1 of [rect], the picture).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun NativeTouchLayer(
    rect: VideoRect,
    onEvents: (List<TouchPointerEvent>) -> Unit,
    onCleanup: (List<TouchPointerEvent>) -> Unit,
) {
    val tracker = remember { NativeTouchTracker() }
    tracker.rect = rect
    val send by rememberUpdatedState(onEvents)
    val cleanup by rememberUpdatedState(onCleanup)
    DisposableEffect(tracker) {
        onDispose { cleanup(tracker.cancel()) }
    }
    Box(
        Modifier.fillMaxSize().pointerInteropFilter { event ->
            val out = when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                    tracker.onPointerDown(event.point(event.actionIndex))
                MotionEvent.ACTION_MOVE -> tracker.onMove(event.points())
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                    tracker.onPointerUp(event.point(event.actionIndex))
                MotionEvent.ACTION_CANCEL -> tracker.cancel(event.points())
                else -> emptyList()
            }
            if (out.isNotEmpty()) send(out)
            true
        },
    )
}

/** GFN "Mouse trackpad": the whole screen is a laptop-style trackpad ([MouseTrackpad]). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MouseTrackpadLayer(
    sensitivity: Float,
    onPointer: (PointerInput) -> Unit,
    onCleanup: (PointerInput) -> Unit,
) {
    val trackpad = remember { MouseTrackpad(sensitivity) }
    trackpad.sensitivity = sensitivity
    val send by rememberUpdatedState(onPointer)
    val cleanup by rememberUpdatedState(onCleanup)
    val scope = rememberCoroutineScope()
    val holdJob = remember { arrayOfNulls<Job>(1) }
    val fingers = remember { IntArray(1) }
    // The trackpad works in dp, as RN's PanResponder pageX/pageY did.
    val density = LocalDensity.current.density
    fun MotionEvent.dpPoints(skipIndex: Int = -1) =
        points(skipIndex).map { it.copy(x = it.x / density, y = it.y / density) }
    DisposableEffect(trackpad) {
        onDispose {
            holdJob[0]?.cancel()
            trackpad.cancel().forEach { cleanup(it) }
        }
    }
    Box(
        Modifier.fillMaxSize().pointerInteropFilter { event ->
            val now = SystemClock.uptimeMillis()
            val out: List<PointerInput> = when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fingers[0] = 1
                    holdJob[0]?.cancel()
                    holdJob[0] = scope.launch {
                        delay(MouseTrackpad.HOLD_TO_DRAG_MS)
                        trackpad.onHoldTimeout(SystemClock.uptimeMillis(), fingers[0]).forEach { send(it) }
                    }
                    trackpad.onDown(event.dpPoints(), now)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    fingers[0] = event.pointerCount
                    trackpad.onMove(event.dpPoints())
                }
                MotionEvent.ACTION_MOVE -> trackpad.onMove(event.dpPoints())
                MotionEvent.ACTION_POINTER_UP -> {
                    fingers[0] = event.pointerCount - 1
                    trackpad.onMove(event.dpPoints(skipIndex = event.actionIndex))
                }
                MotionEvent.ACTION_UP -> {
                    fingers[0] = 0
                    holdJob[0]?.cancel()
                    trackpad.onUp(now)
                }
                MotionEvent.ACTION_CANCEL -> {
                    fingers[0] = 0
                    holdJob[0]?.cancel()
                    trackpad.cancel()
                }
                else -> emptyList()
            }
            out.forEach { send(it) }
            true
        },
    )
}
