package com.xstreaming.core.ui

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.xstreaming.core.diag.Diagnostics

/**
 * Compose port of src/shared/ui/tvFocus.ts. Every focusable element must show
 * a visible focus state for D-pad navigation on Android TV; pick one of these
 * three, matching the RN variant the screen used:
 *
 * - [tvFocusRing]: plain 2dp ring (stream rail, small controls)
 * - [tvFocusBold]: ring + 6% grow (buttons, chips, tiles)
 * - [tvFocusRow]: ring + tinted fill, no grow (wide rows that would overflow)
 *
 * Apply the modifier before `clickable`/`focusable` so it observes their focus.
 */
private val DefaultShape = RoundedCornerShape(8.dp)

/*
 * The focus visuals keep the SAME modifier chain focused or not -- only parameters change (a
 * transparent border, scale 1f, zIndex 0f when unfocused). They used to insert and remove the
 * border/scale/zIndex/background nodes in front of the focusable on every focus change; inside a
 * LazyColumn/LazyVerticalGrid that left Compose 1.4's focus search visiting a node it could not
 * resolve, and the next D-pad press crashed in FocusTargetModifierNode.fetchFocusProperties
 * (IllegalStateException: Check failed). TvFocusScrollTest drives the real modifiers through a
 * long lazy list; do not make these conditional again.
 */
fun Modifier.tvFocusRing(shape: Shape = DefaultShape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .border(2.dp, if (focused) Palette.focusRing else Color.Transparent, shape)
}

fun Modifier.tvFocusBold(shape: Shape = DefaultShape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .zIndex(if (focused) 10f else 0f)
        .graphicsLayer {
            val scale = if (focused) 1.06f else 1f
            scaleX = scale
            scaleY = scale
        }
        .border(2.dp, if (focused) Palette.focusRing else Color.Transparent, shape)
}

fun Modifier.tvFocusRow(shape: Shape = DefaultShape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .zIndex(if (focused) 10f else 0f)
        .background(if (focused) Palette.focusRing.copy(alpha = 0.16f) else Color.Transparent, shape)
        .border(2.dp, if (focused) Palette.focusRing else Color.Transparent, shape)
}

/**
 * requestFocus that never throws: a requester that is not attached yet (or whose item has left a
 * lazy list) raises IllegalStateException, which on a TV must not take the app down. A failure is
 * written to the debug log under [tag].
 */
fun FocusRequester.requestFocusSafely(tag: String): Boolean =
    runCatching { requestFocus() }
        .onFailure { Diagnostics.logError("focus request failed: $tag", it) }
        .isSuccess

/** What the hardware is: Android TV / Google TV (leanback), ignoring the user's UI-mode choice. */
fun Context.isTelevisionDevice(): Boolean {
    val uiMode = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature("android.software.leanback")
}

/** Whether to use the TV layout and behaviour: the device, unless Settings forces phone or TV. */
fun Context.isTelevision(): Boolean = UiMode.resolve(UiMode.current(this), isTelevisionDevice())

@Composable
fun rememberIsTelevision(): Boolean {
    val context = LocalContext.current
    UiMode.current(context) // load the stored choice before observing it
    val mode by UiMode.mode.collectAsState()
    return remember(context, mode) { UiMode.resolve(mode, context.isTelevisionDevice()) }
}
