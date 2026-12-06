package com.xstreaming.gamepad.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.xstreaming.core.ui.tvFocusRing
import kotlin.math.roundToInt

/**
 * The editor's react-native-draggable: an element at ([x], [y]) dp, [width] x
 * [height] dp, that follows the finger and reports where it was let go
 * (top-left, dp) through [onDragEnd]. A tap (or Enter / D-pad center on TV)
 * calls [onTap]. The parent decides the final position (it snaps to the grid),
 * so the dragged offset is dropped once the gesture ends.
 */
@Composable
internal fun DraggableItem(
    x: Double,
    y: Double,
    width: Double,
    height: Double,
    onTap: () -> Unit,
    onDragEnd: (left: Double, top: Double) -> Unit,
    modifier: Modifier = Modifier,
    focusShape: Shape? = null,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    var drag by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf(false) }
    val tap by rememberUpdatedState(onTap)
    val end by rememberUpdatedState(onDragEnd)
    val curX by rememberUpdatedState(x)
    val curY by rememberUpdatedState(y)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .zIndex(if (dragging) 5f else 0f)
            .offset {
                IntOffset(
                    (x.dp.toPx() + drag.x).roundToInt(),
                    (y.dp.toPx() + drag.y).roundToInt(),
                )
            }
            .size(width.dp, height.dp)
            .then(if (focusShape != null) Modifier.tvFocusRing(focusShape) else Modifier.tvFocusRing())
            .onKeyEvent { event ->
                // Native key codes: Key.DirectionCenter / NumPadEnter / ButtonA are still
                // experimental in this Compose version.
                val code = event.nativeKeyEvent.keyCode
                val isConfirm = code == AndroidKeyEvent.KEYCODE_ENTER || code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER || code == AndroidKeyEvent.KEYCODE_BUTTON_A
                if (isConfirm && event.type == KeyEventType.KeyUp) {
                    tap()
                    true
                } else {
                    isConfirm
                }
            }
            .focusable()
            .pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = {
                        val leftDp = curX + drag.x / density.density
                        val topDp = curY + drag.y / density.density
                        end(leftDp, topDp)
                        drag = Offset.Zero
                        dragging = false
                    },
                    onDragCancel = {
                        drag = Offset.Zero
                        dragging = false
                    },
                ) { change, amount ->
                    change.consume()
                    drag += amount
                }
            },
    ) { content() }
}
