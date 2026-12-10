package com.xstreaming.gamepad.ui

import com.xstreaming.core.ui.PadSkin
import com.xstreaming.gamepad.model.ButtonConfig
import com.xstreaming.gamepad.model.GamepadLayout

/** The family of shape a pad control is drawn as in a skin. */
enum class PadShape {
    /** A/B/X/Y and the macro buttons. */
    FACE,

    /** One arm of the D-pad. */
    DPAD,

    /** A shoulder or trigger. */
    BAR,

    /** L3/R3, View, Menu and Nexus. */
    SMALL,

    /** A thumbstick. */
    STICK,

    /** Anything a skin does not draw (keyboard-key chips): stays as the standard artwork. */
    UNSKINNED,
}

/** The icon of a [PadShape.SMALL] button that shows a picture instead of a label. */
enum class PadIcon { VIEW, MENU, XBOX }

/** Which way a D-pad arm points, as a unit vector in screen space (y grows downwards). */
enum class PadDirection(val dx: Float, val dy: Float) { UP(0f, -1f), DOWN(0f, 1f), LEFT(-1f, 0f), RIGHT(1f, 0f) }

/** Concentric radii of a drawn thumbstick socket, as fractions of its outer radius. */
data class StickRings(val well: Float, val inner: Float)

/**
 * Pure facts about how skins draw the pad (Xbox glyphs): which shape each control has, its label
 * and icon, and a few proportions. No Compose here so it can be unit tested.
 */
object PadSkinSpec {
    fun shape(name: String): PadShape = when {
        name == "A" || name == "B" || name == "X" || name == "Y" -> PadShape.FACE
        GamepadLayout.isMacroButtonName(name) -> PadShape.FACE
        direction(name) != null -> PadShape.DPAD
        name == "LeftShoulder" || name == "RightShoulder" || name == "LeftTrigger" || name == "RightTrigger" -> PadShape.BAR
        name == "LeftThumb" || name == "RightThumb" || icon(name) != null -> PadShape.SMALL
        name == ButtonConfig.LEFT_STICK || name == ButtonConfig.RIGHT_STICK -> PadShape.STICK
        else -> PadShape.UNSKINNED
    }

    fun direction(name: String): PadDirection? = when (name) {
        "DPadUp" -> PadDirection.UP
        "DPadDown" -> PadDirection.DOWN
        "DPadLeft" -> PadDirection.LEFT
        "DPadRight" -> PadDirection.RIGHT
        else -> null
    }

    fun icon(name: String): PadIcon? = when (name) {
        "View" -> PadIcon.VIEW
        "Menu" -> PadIcon.MENU
        "Nexus" -> PadIcon.XBOX
        else -> null
    }

    /** The text drawn on a control (Xbox glyphs), or null when it shows an icon or arrow instead. */
    fun label(name: String): String? = when (shape(name)) {
        PadShape.FACE, PadShape.BAR -> GamepadArt.shortLabel(name)
        PadShape.SMALL -> if (icon(name) == null) GamepadArt.shortLabel(name) else null
        else -> null
    }

    /** Label size at scale 1, in sp. */
    fun labelSize(shape: PadShape): Float = when (shape) {
        PadShape.FACE -> 24f
        PadShape.BAR -> 14f
        else -> 12f
    }

    /** Sockets of a thumbstick of outer radius 1: the dark well and the ring inside it. */
    val stickRings = StickRings(well = 0.886f, inner = 0.686f)

    /** The stick cap of a fixed pad's socket, as a fraction of the socket's outer radius. */
    const val FIXED_CAP_FRACTION = 0.4f

    /** How far the keycap's depth shows below its face, as a fraction of the control's short side. */
    const val KEYCAP_DEPTH = 0.09f

    /** How far a pressed keycap's face sinks, as a fraction of the control's short side. */
    const val KEYCAP_SINK = 0.07f

    /**
     * Vertical shift of a label from the centre of its box, as a fraction of the short side: the
     * keycap's face sits above its depth, and sinks while pressed. Other skins keep labels centred.
     */
    fun labelShift(skin: PadSkin, pressed: Boolean): Float = when (skin) {
        PadSkin.KEYCAP -> -KEYCAP_DEPTH / 2 + if (pressed) KEYCAP_SINK else 0f
        else -> 0f
    }

    /** Where a fixed pad's cap sits: [handle] (each axis -1..1) times the room the cap has to move. */
    fun fixedCapTravel(outer: Float, capRadius: Float): Float = (outer - capRadius).coerceAtLeast(0f)
}
