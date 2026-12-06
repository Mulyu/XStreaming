package com.xstreaming.input

import com.xstreaming.core.data.KeyValueStore

/**
 * Port of features/physical-input/model/mouseLook.ts: whether pushing a
 * physical mouse up flips the right stick on Xbox. Stored as an MMKV boolean
 * under "user.mouseLookReverseY.xbox"; the default (true) looks up, because
 * an unflipped mouse looked down on real devices.
 */
class MouseLookStore(private val store: KeyValueStore) {
    fun reverseYXbox(): Boolean = try {
        store.getBoolean(XBOX_KEY) ?: DEFAULT_XBOX
    } catch (_: Throwable) {
        DEFAULT_XBOX
    }

    fun setReverseYXbox(value: Boolean) {
        try {
            store.putBoolean(XBOX_KEY, value)
        } catch (_: Throwable) {
        }
    }

    /** Drops the stored choice so the default applies again. */
    fun reset() {
        try {
            store.remove(XBOX_KEY)
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val XBOX_KEY = "user.mouseLookReverseY.xbox"
        const val DEFAULT_XBOX = true
    }
}

/**
 * The RN stream screen's handleMouseAimMove + applyAim for xCloud: a mouse
 * move becomes a right-stick velocity that recentres [RECENTRE_MS] after the
 * mouse stops. Sensitivity and acceleration come from the game's swipe-aim
 * profile ([PHYSICAL_SENSITIVITY] when it has none), as in the RN app.
 */
data class MouseAim(
    val swipeSensitivity: Int = 0,
    val swipeAcceleration: Int = 0,
    val swipeInvertY: Boolean = false,
    val reverseY: Boolean = MouseLookStore.DEFAULT_XBOX,
) {
    /**
     * Right stick (x, y) for one mouse move of ([dx], [rawDy]) px, in the
     * values the RN app wrote to gpState (and VirtualPadEngine writes to
     * [GamepadFrame.rightY]), so the result goes into a frame as is.
     */
    fun stick(dx: Float, rawDy: Float): Pair<Float, Float> {
        val dy = if (reverseY) -rawDy else rawDy
        val sensitivity = (if (swipeSensitivity != 0) swipeSensitivity else PHYSICAL_SENSITIVITY) * SENSITIVITY_SCALE
        val acceleration = swipeAcceleration * ACCELERATION_SCALE
        val boost = if (acceleration > 0) 1f + acceleration * kotlin.math.hypot(dx, dy) else 1f
        val x = dx * sensitivity * boost
        val y = dy * sensitivity * boost
        // As RN applyAim: negate unless the profile inverts swipe aim.
        return shape(x) to shape(if (swipeInvertY) y else -y)
    }

    companion object {
        const val PHYSICAL_SENSITIVITY = 20
        const val SENSITIVITY_SCALE = 0.0025f
        const val ACCELERATION_SCALE = 0.0003f
        const val RECENTRE_MS = 60L
        private const val DEADZONE_FLOOR = 0.2f

        /** RN shapeSwipeAim: any output is floored above a typical game dead zone. */
        fun shape(value: Float): Float {
            val clamped = value.coerceIn(-1f, 1f)
            if (clamped == 0f) return 0f
            return kotlin.math.sign(clamped) * (DEADZONE_FLOOR + (1 - DEADZONE_FLOOR) * kotlin.math.abs(clamped))
        }
    }
}
