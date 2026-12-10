package com.xstreaming.gamepad.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.R
import com.xstreaming.core.ui.PadSkin
import com.xstreaming.core.ui.Palette
import com.xstreaming.gamepad.model.GamepadLayout

/**
 * Button artwork. The pad buttons use the same vector drawables the in-game
 * touch controls (touchcontrols/ButtonView) draw, so the editor shows each
 * button exactly as it looks while playing.
 */
object GamepadArt {
    @DrawableRes
    fun drawableFor(name: String): Int? = when (name) {
        "LeftTrigger" -> R.drawable.control_button_lt
        "RightTrigger" -> R.drawable.control_button_rt
        "LeftShoulder" -> R.drawable.control_button_lb
        "RightShoulder" -> R.drawable.control_button_rb
        "A" -> R.drawable.control_button_a
        "B" -> R.drawable.control_button_b
        "X" -> R.drawable.control_button_x
        "Y" -> R.drawable.control_button_y
        "LeftThumb" -> R.drawable.control_button_left_joystick_down
        "RightThumb" -> R.drawable.control_button_right_joystick_down
        "View" -> R.drawable.control_button_view
        "Nexus" -> R.drawable.control_button_xbox
        "Menu" -> R.drawable.control_button_menu
        "DPadUp" -> R.drawable.control_button_up
        "DPadLeft" -> R.drawable.control_button_left
        "DPadDown" -> R.drawable.control_button_down
        "DPadRight" -> R.drawable.control_button_right
        else -> null
    }

    /** The touchcontrols/ButtonView drawable base name ("control_button_a"). */
    fun buttonViewName(name: String): String? = when (name) {
        "LeftTrigger" -> "control_button_lt"
        "RightTrigger" -> "control_button_rt"
        "LeftShoulder" -> "control_button_lb"
        "RightShoulder" -> "control_button_rb"
        "A" -> "control_button_a"
        "B" -> "control_button_b"
        "X" -> "control_button_x"
        "Y" -> "control_button_y"
        "LeftThumb" -> "control_button_left_joystick_down"
        "RightThumb" -> "control_button_right_joystick_down"
        "View" -> "control_button_view"
        "Nexus" -> "control_button_xbox"
        "Menu" -> "control_button_menu"
        "DPadUp" -> "control_button_up"
        "DPadLeft" -> "control_button_left"
        "DPadDown" -> "control_button_down"
        "DPadRight" -> "control_button_right"
        else -> null
    }

    fun macroColor(name: String): Color = when (name) {
        "Macro2" -> Palette.Pad.macro2
        "Macro3" -> Palette.Pad.macro3
        else -> Palette.Pad.macro1
    }

    fun macroColorDown(name: String): Color = when (name) {
        "Macro2" -> Palette.Pad.macro2Down
        "Macro3" -> Palette.Pad.macro3Down
        else -> Palette.Pad.macro1Down
    }

    /** Short label of a button for lists and the macro editor. */
    fun shortLabel(name: String): String = when (name) {
        "LeftShoulder" -> "LB"
        "RightShoulder" -> "RB"
        "LeftTrigger" -> "LT"
        "RightTrigger" -> "RT"
        "LeftThumb" -> "L3"
        "RightThumb" -> "R3"
        "DPadUp" -> "↑"
        "DPadDown" -> "↓"
        "DPadLeft" -> "←"
        "DPadRight" -> "→"
        "Macro1" -> "M1"
        "Macro2" -> "M2"
        "Macro3" -> "M3"
        else -> name
    }
}

/**
 * A pad button's face at its canonical size times [scale], in [skin] (the bundled artwork for
 * [PadSkin.STANDARD], and for any control a skin does not draw).
 */
@Composable
fun PadButtonFace(
    name: String,
    scale: Double,
    modifier: Modifier = Modifier,
    pressed: Boolean = false,
    skin: PadSkin = PadSkin.STANDARD,
) {
    val (w, h) = GamepadLayout.baseSize(name)
    val sizeMod = modifier.size((w * scale).dp, (h * scale).dp)
    val painter = PadSkinPainters.of(skin)
    if (painter != null && PadSkinSpec.shape(name) != PadShape.UNSKINNED) {
        SkinnedFace(painter, name, scale, pressed, sizeMod)
        return
    }
    val drawable = GamepadArt.drawableFor(name)
    when {
        drawable != null -> Image(painter = painterResource(drawable), contentDescription = name, modifier = sizeMod)
        GamepadLayout.isMacroButtonName(name) -> Box(
            modifier = sizeMod.background(
                if (pressed) GamepadArt.macroColorDown(name) else GamepadArt.macroColor(name),
                CircleShape,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = GamepadArt.shortLabel(name),
                color = Palette.white,
                fontWeight = FontWeight.Bold,
                fontSize = (16 * scale).sp,
            )
        }
        else -> Box(
            modifier = sizeMod.background(Palette.white.copy(alpha = 0.2f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = GamepadArt.shortLabel(name), color = Palette.white, fontSize = 11.sp)
        }
    }
}

/** One control drawn by a skin: its chrome on a canvas, and its label (if any) centred on top. */
@Composable
private fun SkinnedFace(painter: PadSkinPainter, name: String, scale: Double, pressed: Boolean, modifier: Modifier) {
    val shape = PadSkinSpec.shape(name)
    val (w, h) = GamepadLayout.baseSize(name)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            if (shape == PadShape.STICK) {
                // The editor's stand-in for a stick: its idle socket.
                val outer = size.minDimension / 2
                painter.stick(this, center, outer, center, outer * PadSkinSpec.FIXED_CAP_FRACTION, active = false)
            } else {
                painter.button(this, name, pressed)
            }
        }
        PadSkinSpec.label(name)?.let { label ->
            Text(
                text = label,
                color = painter.labelColor(shape, pressed),
                fontFamily = painter.labelFont,
                fontWeight = painter.labelWeight,
                fontSize = (PadSkinSpec.labelSize(shape) * scale).sp,
                modifier = Modifier.offset(y = (PadSkinSpec.labelShift(painter.skin, pressed) * minOf(w, h) * scale).dp),
            )
        }
    }
}

/** A GFN keyboard-key button: a labeled chip. */
@Composable
fun KeyChipFace(label: String, width: Double, height: Double, scale: Double, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .size((width * scale).dp, (height * scale).dp)
            .background(Palette.white.copy(alpha = 0.06f), shape)
            .border(1.dp, Palette.text.copy(alpha = 0.16f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Palette.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}
