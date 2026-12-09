package com.xstreaming.core.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/**
 * Lets a gamepad / remote / keyboard adjust a slider: left and right (D-pad or stick pressed as D-pad)
 * move it one step, and are consumed so focus does not jump to a neighbour. Material 3's Slider of this
 * version only reacts to touch. [onStep] gets -1 or +1.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.sliderKeys(onStep: (direction: Int) -> Unit): Modifier = onPreviewKeyEvent { event ->
    val direction = when (event.key) {
        Key.DirectionLeft -> -1
        Key.DirectionRight -> 1
        else -> return@onPreviewKeyEvent false
    }
    // Act on key down (and its repeats); swallow the matching key up so nothing else sees half a press.
    if (event.type == KeyEventType.KeyDown) onStep(direction)
    true
}
