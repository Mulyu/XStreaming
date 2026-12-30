package com.xstreaming.gamepad.model

import com.google.gson.JsonObject
import kotlin.math.roundToLong

/**
 * Port of features/controller-customization/lib/gamepadLayout.ts and
 * virtualMacro.ts: the touch-controller layout model shared by the editor
 * and the in-game overlay. Positions are top-left, in dp of the play surface
 * (RN's logical pixels), exactly as the RN app stores them.
 */
data class ButtonConfig(
    val name: String,
    val x: Double,
    val y: Double,
    val scale: Double? = null,
    val show: Boolean? = null,
    val width: Double? = null,
    val height: Double? = null,
    val turbo: Boolean? = null,
    val holdToggle: Boolean? = null,
    val macroSteps: List<MacroStep>? = null,
    /** "button" or "key" (a GFN keyboard-key button). */
    val kind: String? = null,
    val keyVk: Int? = null,
    val keyLabel: String? = null,
    val macroLoopEnabled: Boolean? = null,
    val macroLoopIntervalMs: Int? = null,
    /** Every field as it was read, so fields this app does not know survive a save. */
    val raw: JsonObject? = null,
) {
    val isShown: Boolean get() = show ?: true
    val isKey: Boolean get() = kind == KIND_KEY
    val isStick: Boolean get() = name == LEFT_STICK || name == RIGHT_STICK

    companion object {
        const val KIND_KEY = "key"
        const val LEFT_STICK = "LeftStick"
        const val RIGHT_STICK = "RightStick"
    }
}

/** One step of a macro button's action sequence. */
data class MacroStep(
    /** "buttons" or "stick". */
    val type: String = TYPE_BUTTONS,
    val buttons: List<String> = listOf("A"),
    /** "left" or "right". */
    val stick: String = "left",
    val x: Double = 0.0,
    val y: Double = 0.0,
    val durationMs: Int = 80,
    val waitAfterMs: Int = 0,
) {
    val isStick: Boolean get() = type == TYPE_STICK

    companion object {
        const val TYPE_BUTTONS = "buttons"
        const val TYPE_STICK = "stick"
    }
}

object GamepadLayout {
    /** The swipe-aim trackpad is a layout element (a rectangle), not a button. */
    const val SWIPE_AIM_NAME = "SwipeAim"
    const val SWIPE_AIM_MIN = 80.0

    /** Editor drag snapping; matches the editor's grid background. */
    const val SNAP_GRID = 20.0

    val MACRO_BUTTON_NAMES: List<String> = listOf("Macro1", "Macro2", "Macro3")

    val MACRO_ALLOWED_BUTTONS: List<String> = listOf(
        "A", "B", "X", "Y",
        "LeftShoulder", "RightShoulder", "LeftTrigger", "RightTrigger",
        "View", "Menu", "LeftThumb", "RightThumb",
        "DPadUp", "DPadDown", "DPadLeft", "DPadRight",
        "Nexus",
    )

    const val DEFAULT_MACRO_LOOP_INTERVAL_MS = 500

    fun isMacroButtonName(name: String?): Boolean = name != null && name in MACRO_BUTTON_NAMES

    /** Canonical on-screen base size (before scale), shared by editor and game. */
    fun baseSize(name: String): Pair<Double, Double> = when {
        name == "A" || name == "B" || name == "X" || name == "Y" -> 60.0 to 60.0
        name.contains("DPad") -> 70.0 to 70.0
        isMacroButtonName(name) -> 60.0 to 60.0
        else -> 50.0 to 50.0
    }

    fun snapToGrid(value: Double, grid: Double = SNAP_GRID): Double = jsRound(value / grid) * grid

    /** Snaps so the element's centre, not its top-left corner, lands on the grid. */
    fun snapCenterToGrid(
        left: Double,
        top: Double,
        width: Double,
        height: Double,
        grid: Double = SNAP_GRID,
    ): Pair<Double, Double> =
        (snapToGrid(left + width / 2, grid) - width / 2) to (snapToGrid(top + height / 2, grid) - height / 2)

    fun defaultSwipePad(width: Double, height: Double): ButtonConfig = ButtonConfig(
        name = SWIPE_AIM_NAME,
        x = jsRound(width * 0.5),
        y = jsRound(height * 0.2),
        width = jsRound(width * 0.42),
        height = jsRound(height * 0.55),
        show = true,
    )

    fun ensureSwipePad(buttons: List<ButtonConfig>, fallback: ButtonConfig): List<ButtonConfig> =
        if (buttons.any { it.name == SWIPE_AIM_NAME }) buttons else buttons + fallback

    fun defaultMacroButtons(width: Double, height: Double): List<ButtonConfig> =
        MACRO_BUTTON_NAMES.mapIndexed { index, name ->
            ButtonConfig(
                name = name,
                x = jsRound(width * 0.5 - 30),
                y = jsRound(height - 130 - index * 70),
                scale = 1.0,
                show = true,
            )
        }

    /**
     * Adds missing macro slots; a legacy single "Macro" entry becomes Macro1 in
     * place (keeping its position), unless the layout already has a Macro1.
     */
    fun ensureMacroButtons(buttons: List<ButtonConfig>, fallback: List<ButtonConfig>): List<ButtonConfig> {
        var next = buttons
        val legacy = next.indexOfFirst { it.name == "Macro" }
        if (legacy != -1 && next.none { it.name == "Macro1" }) {
            next = next.mapIndexed { i, b -> if (i == legacy) b.copy(name = "Macro1") else b }
        }
        val missing = fallback.filter { f -> next.none { it.name == f.name } }
        return if (missing.isEmpty()) next else next + missing
    }

    /** The one default layout, shared by the in-game overlay and the editors. */
    fun buildDefault(width: Double, height: Double): List<ButtonConfig> {
        val nexusLeft = width * 0.5 - 20
        val viewLeft = width * 0.5 - 100
        val menuLeft = width * 0.5 + 60
        fun b(name: String, x: Double, y: Double, scale: Double? = 1.0) =
            ButtonConfig(name = name, x = x, y = y, scale = scale, show = true)
        return listOf(
            b("LeftTrigger", 30.0, 40.0),
            b("RightTrigger", width - 30, 40.0),
            b("LeftShoulder", 30.0, 100.0),
            b("RightShoulder", width - 30, 110.0),
            b("A", width - 90, height - 60),
            b("B", width - 40, height - 110),
            b("X", width - 140, height - 110),
            b("Y", width - 90, height - 160),
            b("LeftThumb", 210.0, height - 80),
            b("RightThumb", width - 235, height - 70),
            b("View", viewLeft, height - 30),
            b("Nexus", nexusLeft, height - 50),
            b("Menu", menuLeft, height - 30),
            b("DPadUp", 85.0, height - 145, null),
            b("DPadLeft", 35.0, height - 95, null),
            b("DPadDown", 85.0, height - 45, null),
            b("DPadRight", 135.0, height - 95, null),
            b(ButtonConfig.LEFT_STICK, 175.0, height - 205, null),
            b(ButtonConfig.RIGHT_STICK, width - 265, height - 195, null),
        ) + defaultMacroButtons(width, height) + defaultSwipePad(width, height)
    }

    /**
     * What the editor and the game show for a profile: its saved layout with
     * any newer elements added, or the default layout when nothing is saved.
     */
    fun resolve(saved: List<ButtonConfig>?, width: Double, height: Double): List<ButtonConfig> {
        if (saved == null) return buildDefault(width, height)
        val withMacro = ensureMacroButtons(saved, defaultMacroButtons(width, height))
        return ensureSwipePad(withMacro, defaultSwipePad(width, height))
    }

    /** The fixed (non-free) stick pad is drawn at this size whatever the layout says. */
    const val FIXED_STICK_SIZE = 120.0

    /** Buttons never shrink or grow past these factors of their saved size when the surface changes. */
    const val FIT_MIN = 0.6
    const val FIT_MAX = 1.6

    /**
     * Re-fits a layout saved on a [refW] x [refH] surface to a [width] x [height] one
     * (split screen, rotation, a different display). Each element keeps its centre at
     * the same fraction of the screen; buttons grow or shrink with the smaller of the
     * two axis ratios, so a round button stays round; the swipe-aim pad follows each
     * axis. Returns [buttons] untouched when the sizes already match or are unusable.
     */
    fun fitToSurface(
        buttons: List<ButtonConfig>,
        refW: Double,
        refH: Double,
        width: Double,
        height: Double,
    ): List<ButtonConfig> {
        if (refW <= 0 || refH <= 0 || width <= 0 || height <= 0) return buttons
        if (refW == width && refH == height) return buttons
        val sx = width / refW
        val sy = height / refH
        val s = minOf(sx, sy).coerceIn(FIT_MIN, FIT_MAX)
        return buttons.map { b ->
            when {
                b.name == SWIPE_AIM_NAME -> {
                    val w = b.width ?: 300.0
                    val h = b.height ?: 260.0
                    val nw = w * sx
                    val nh = h * sy
                    b.copy(
                        x = (b.x + w / 2) * sx - nw / 2,
                        y = (b.y + h / 2) * sy - nh / 2,
                        width = nw,
                        height = nh,
                    )
                }
                b.isStick -> b.copy(
                    x = (b.x + FIXED_STICK_SIZE / 2) * sx - FIXED_STICK_SIZE / 2,
                    y = (b.y + FIXED_STICK_SIZE / 2) * sy - FIXED_STICK_SIZE / 2,
                )
                else -> {
                    val scale = b.scale ?: 1.0
                    val (bw, bh) = if (b.isKey) (b.width ?: 50.0) to (b.height ?: 50.0) else baseSize(b.name)
                    val w = bw * scale
                    val h = bh * scale
                    val nScale = scale * s
                    b.copy(
                        x = (b.x + w / 2) * sx - bw * nScale / 2,
                        y = (b.y + h / 2) * sy - bh * nScale / 2,
                        scale = nScale,
                    )
                }
            }
        }
    }

    fun normalizeLoopIntervalMs(value: Number?): Int {
        val d = value?.toDouble() ?: return DEFAULT_MACRO_LOOP_INTERVAL_MS
        if (d.isNaN() || d.isInfinite()) return DEFAULT_MACRO_LOOP_INTERVAL_MS
        return jsRound(d).coerceIn(0.0, 10000.0).toInt()
    }

    private fun normalizeAxis(value: Double?): Double {
        if (value == null || value.isNaN() || value.isInfinite()) return 0.0
        return (jsRound(value * 100) / 100).coerceIn(-1.0, 1.0)
    }

    /**
     * normalizeMacroStep: unknown buttons dropped, duplicates removed, empty
     * falls back to [fallbackButton]; durations clamped like the RN app.
     */
    fun normalizeStep(step: MacroStep, fallbackButton: String = "A"): MacroStep =
        normalizeStepFields(
            type = step.type,
            buttons = step.buttons,
            stick = step.stick,
            x = step.x,
            y = step.y,
            durationMs = step.durationMs.toDouble(),
            waitAfterMs = step.waitAfterMs.toDouble(),
            fallbackButton = fallbackButton,
        )

    fun normalizeStepFields(
        type: String?,
        buttons: List<String>?,
        stick: String?,
        x: Double?,
        y: Double?,
        durationMs: Double?,
        waitAfterMs: Double?,
        fallbackButton: String = "A",
    ): MacroStep {
        val allowed = buttons.orEmpty().filter { it in MACRO_ALLOWED_BUTTONS }.distinct()
        return MacroStep(
            type = if (type == MacroStep.TYPE_STICK) MacroStep.TYPE_STICK else MacroStep.TYPE_BUTTONS,
            buttons = allowed.ifEmpty { listOf(fallbackButton) },
            stick = if (stick == "right") "right" else "left",
            x = normalizeAxis(x),
            y = normalizeAxis(y),
            durationMs = durationMs?.takeIf { !it.isNaN() && !it.isInfinite() }
                ?.let { jsRound(it).coerceIn(30.0, 5000.0).toInt() } ?: 80,
            waitAfterMs = waitAfterMs?.takeIf { !it.isNaN() && !it.isInfinite() }
                ?.let { jsRound(it).coerceIn(0.0, 3000.0).toInt() } ?: 0,
        )
    }

    /** JS Math.round: halves round towards +infinity. */
    fun jsRound(value: Double): Double = Math.floor(value + 0.5)

    /** Whole numbers as integers, like JSON.stringify writes them. */
    internal fun isWhole(value: Double): Boolean =
        !value.isNaN() && !value.isInfinite() && value == value.roundToLong().toDouble() &&
            Math.abs(value) < 9.0E15
}
