package com.xstreaming.input

import android.os.Handler
import android.os.Looper
import kotlin.math.sqrt

/**
 * Port of features/physical-input/model/gamepadMapper.ts: keyboard/mouse ->
 * gamepad for providers with no keyboard or mouse channel of their own
 * (xCloud). The caller's [Sink] drives its own press/stick handlers, so
 * mapped input takes the same path as the on-screen pad.
 */
class KeyMouseGamepadMapper(
    private val sink: Sink,
    private val bindings: KeyMouseBindings = KeyMouseBindingDefaults.DEFAULT,
    private val scheduler: Scheduler = MainThreadScheduler,
) {
    interface Sink {
        fun press(control: GamepadControl)
        fun release(control: GamepadControl)

        /** Left stick, -1..1, screen-down positive Y (forward is negative). */
        fun moveLeftStick(x: Float, y: Float)
    }

    /** Runs a delayed task; the returned handle cancels it. */
    fun interface Scheduler {
        fun schedule(delayMs: Long, task: () -> Unit): () -> Unit
    }

    // Count per control, so two inputs on one control (C and Ctrl -> B)
    // don't release it while the other is still held.
    private val held = LinkedHashMap<GamepadControl, Int>()
    private val keyHeld = HashMap<Int, GamepadControl>()
    private val mouseHeld = HashMap<Int, GamepadControl>()
    private val stickKeys = LinkedHashMap<Int, StickDirection>()
    private val wheelCancels = LinkedHashSet<() -> Unit>()
    private var stickX = 0f
    private var stickY = 0f

    private fun acquire(control: GamepadControl) {
        val count = held[control] ?: 0
        held[control] = count + 1
        if (count == 0) sink.press(control)
    }

    private fun drop(control: GamepadControl) {
        val count = held[control] ?: 0
        if (count <= 1) {
            held.remove(control)
            if (count == 1) sink.release(control)
        } else {
            held[control] = count - 1
        }
    }

    private fun updateStick() {
        val dirs = stickKeys.values.toSet()
        var x = 0f
        var y = 0f
        if (StickDirection.RIGHT in dirs) x += 1f
        if (StickDirection.LEFT in dirs) x -= 1f
        if (StickDirection.UP in dirs) y -= 1f
        if (StickDirection.DOWN in dirs) y += 1f
        // Diagonals are normalized so they don't outrun straight movement.
        if (x != 0f && y != 0f) {
            x *= SQRT1_2
            y *= SQRT1_2
        }
        if (x != stickX || y != stickY) {
            stickX = x
            stickY = y
            sink.moveLeftStick(x, y)
        }
    }

    fun key(keyCode: Int, down: Boolean) {
        when (val target = bindings.keys[keyCode] ?: return) {
            is KeyBindingTarget.Stick -> {
                if (down) stickKeys[keyCode] = target.direction else stickKeys.remove(keyCode)
                updateStick()
            }
            is KeyBindingTarget.Button -> {
                val control = target.control
                if (down) {
                    if (!keyHeld.containsKey(keyCode)) {
                        keyHeld[keyCode] = control
                        acquire(control)
                    }
                } else if (keyHeld.containsKey(keyCode)) {
                    keyHeld.remove(keyCode)
                    drop(control)
                }
            }
        }
    }

    fun mouseButton(button: Int, down: Boolean) {
        val control = bindings.mouse[button] ?: return
        if (down) {
            if (!mouseHeld.containsKey(button)) {
                mouseHeld[button] = control
                acquire(control)
            }
        } else if (mouseHeld.containsKey(button)) {
            mouseHeld.remove(button)
            drop(control)
        }
    }

    /** Wheel notches tap a shoulder: up = previous weapon (LB), down = next (RB). */
    fun wheel(x: Float, y: Float) {
        val delta = if (y != 0f) y else x
        if (delta == 0f) return
        val control = if (delta > 0f) GamepadControl.LEFT_SHOULDER else GamepadControl.RIGHT_SHOULDER
        acquire(control)
        var cancel: (() -> Unit)? = null
        cancel = scheduler.schedule(WHEEL_TAP_MS) {
            cancel?.let { wheelCancels.remove(it) }
            drop(control)
        }
        wheelCancels.add(cancel)
    }

    /** Releases everything held (focus loss, capture released). */
    fun releaseAll() {
        wheelCancels.forEach { it() }
        wheelCancels.clear()
        keyHeld.clear()
        mouseHeld.clear()
        stickKeys.clear()
        held.keys.toList().forEach { sink.release(it) }
        held.clear()
        updateStick()
    }

    companion object {
        const val WHEEL_TAP_MS = 60L
        private val SQRT1_2 = (1.0 / sqrt(2.0)).toFloat()

        val MainThreadScheduler = Scheduler { delayMs, task ->
            val handler = Handler(Looper.getMainLooper())
            val runnable = Runnable { task() }
            handler.postDelayed(runnable, delayMs)
            ({ handler.removeCallbacks(runnable) })
        }
    }
}
