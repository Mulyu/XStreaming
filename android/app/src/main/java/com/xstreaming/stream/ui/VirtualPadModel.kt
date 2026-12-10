package com.xstreaming.stream.ui

import com.xstreaming.gamepad.model.ButtonConfig
import com.xstreaming.gamepad.model.GamepadLayout
import com.xstreaming.gamepad.model.SwipeConfig
import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadFrame
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/** A delayed callback that can be called off. */
fun interface PadCancellable {
    fun cancel()
}

/** Delayed callbacks for the virtual pad: a main-thread Handler in the app, a fake clock in tests. */
fun interface PadTimers {
    fun after(delayMs: Long, block: () -> Unit): PadCancellable
}

/** RN gpState button names -> [GamepadButtons] bits (triggers are axes, not bits). */
object VirtualPadButtons {
    fun bit(name: String): Int = when (name) {
        "A" -> GamepadButtons.A
        "B" -> GamepadButtons.B
        "X" -> GamepadButtons.X
        "Y" -> GamepadButtons.Y
        "DPadUp" -> GamepadButtons.DPAD_UP
        "DPadDown" -> GamepadButtons.DPAD_DOWN
        "DPadLeft" -> GamepadButtons.DPAD_LEFT
        "DPadRight" -> GamepadButtons.DPAD_RIGHT
        "LeftShoulder" -> GamepadButtons.LEFT_SHOULDER
        "RightShoulder" -> GamepadButtons.RIGHT_SHOULDER
        "LeftThumb" -> GamepadButtons.LEFT_THUMB
        "RightThumb" -> GamepadButtons.RIGHT_THUMB
        "View" -> GamepadButtons.VIEW
        "Menu" -> GamepadButtons.MENU
        "Nexus" -> GamepadButtons.NEXUS
        else -> 0
    }
}

/**
 * One pad as the game sees it, from a physical controller and the on-screen
 * pad together: buttons of either, the stronger deflection of each axis and
 * the deeper pull of each trigger.
 */
fun mergeFrames(a: GamepadFrame, b: GamepadFrame): GamepadFrame {
    fun axis(x: Float, y: Float) = if (abs(y) > abs(x)) y else x
    return a.copy(
        buttons = a.buttons or b.buttons,
        leftX = axis(a.leftX, b.leftX),
        leftY = axis(a.leftY, b.leftY),
        rightX = axis(a.rightX, b.rightX),
        rightY = axis(a.rightY, b.rightY),
        leftTrigger = max(a.leftTrigger, b.leftTrigger),
        rightTrigger = max(a.rightTrigger, b.rightTrigger),
    )
}

/** JS Number(value.toFixed(2)). */
internal fun round2(value: Float): Float = (Math.round(value.toDouble() * 100.0) / 100.0).toFloat()

/**
 * Port of the native-stream page's virtual-gamepad state (gpState and its
 * handlers): press/release of on-screen buttons with per-profile turbo and
 * toggle-hold, the Macro1-3 sequences (one shot, loop toggle, hold-to-repeat),
 * stick moves and swipe-aim. Every change is handed to [onFrame] at once, so
 * a quick tap is its own press and release (RN flushVirtualGpState).
 */
class VirtualPadEngine(
    private val timers: PadTimers,
    private val onFrame: (GamepadFrame) -> Unit,
    private val haptic: (Long) -> Unit = {},
) {
    /** settings.vibration: a short buzz on button presses. */
    var vibration: Boolean = false

    /** settings.dead_zone: how far LT must be pulled to count for swipe-aim activation. */
    var deadZone: Double = 0.1

    /** The active profile's swipe-aim settings. */
    var swipe: SwipeConfig = SwipeConfig()
        set(value) {
            field = value
            notifyGate()
        }

    /** Whether swipe-aim applies now (its activation vs LT/LB), on every change of it. */
    var onSwipeGate: (Boolean) -> Unit = {}

    /** Macro buttons whose sequence keeps repeating (drawn with a ring). */
    var onLooping: (Set<String>) -> Unit = {}

    /** Toggle-hold buttons latched on, on every change of them (drawn lit). */
    var onLatched: (Set<String>) -> Unit = {}

    private var lastLatched: Set<String> = emptySet()

    private var buttons = 0
    private var leftTrigger = 0f
    private var rightTrigger = 0f
    private var leftX = 0f
    private var leftY = 0f
    private var rightX = 0f
    private var rightY = 0f
    private var manualLeftThumb = false
    private var lastGate: Boolean? = null

    private var turboNames: Set<String> = emptySet()
    private var holdNames: Set<String> = emptySet()
    private var macroConfigs: Map<String, ButtonConfig> = emptyMap()

    private val turboTimers = HashMap<String, PadCancellable>()
    private val macroTimers = HashMap<String, MutableList<PadCancellable>>()
    private val macroButtons = HashMap<String, MutableSet<String>>()
    private val macroSticks = HashMap<String, MutableSet<String>>()
    private val loopRunning = LinkedHashSet<String>()
    private val turboMacros = HashSet<String>()
    private var swipeReset: PadCancellable? = null
    private var leftThumbRelease: PadCancellable? = null

    /** The pad state now, as pad 0. */
    fun frame(): GamepadFrame = GamepadFrame(
        index = 0,
        buttons = buttons or (if (manualLeftThumb) GamepadButtons.LEFT_THUMB else 0),
        leftX = leftX,
        leftY = leftY,
        rightX = rightX,
        rightY = rightY,
        leftTrigger = leftTrigger,
        rightTrigger = rightTrigger,
    )

    /** The active profile's layout: which buttons turbo, toggle-hold, and the macro sequences. */
    fun setLayout(layout: List<ButtonConfig>) {
        turboNames = layout.filter { it.turbo == true }.map { it.name }.toSet()
        holdNames = layout.filter { it.holdToggle == true }.map { it.name }.toSet()
        macroConfigs = layout.filter { GamepadLayout.isMacroButtonName(it.name) }.associateBy { it.name }
        notifyLatched()
    }

    // ---- buttons ----

    fun pressIn(name: String) {
        if (GamepadLayout.isMacroButtonName(name)) {
            macroPressIn(name)
            return
        }
        if (name in turboNames) {
            startTurbo(name)
            buzz(PRESS_BUZZ_MS)
            return
        }
        if (name == LEFT_THUMB) {
            leftThumbRelease?.cancel()
            leftThumbRelease = null
            manualLeftThumb = if (name in holdNames) !manualLeftThumb else true
            emit()
            buzz(PRESS_BUZZ_MS)
            return
        }
        if (name in holdNames) {
            set(name, !isOn(name))
            emit()
            afterAimButton(name)
            return
        }
        set(name, true)
        emit()
        afterAimButton(name)
        buzz(PRESS_BUZZ_MS)
    }

    fun pressOut(name: String) {
        if (GamepadLayout.isMacroButtonName(name)) {
            // Only a hold-to-repeat run stops on release; a loop toggle or a one-shot keeps going.
            if (name in turboMacros) clearMacro(name)
            return
        }
        if (turboTimers.containsKey(name)) {
            stopTurbo(name)
            return
        }
        if (name == LEFT_THUMB) {
            if (name in holdNames) return
            leftThumbRelease?.cancel()
            leftThumbRelease = timers.after(LEFT_THUMB_RELEASE_MS) {
                leftThumbRelease = null
                manualLeftThumb = false
                emit()
            }
            return
        }
        if (name in holdNames) return
        set(name, false)
        emit()
        afterAimButton(name)
    }

    /** A stick moved: x/y -1..1, screen axes (down is positive), as the stick view reports them. */
    fun stick(right: Boolean, x: Float, y: Float) {
        if (right) {
            rightX = round2(x)
            rightY = round2(y)
        } else {
            leftX = round2(x)
            leftY = round2(y)
        }
        emit()
    }

    /** A double-tap on a stick clicks it in (held while that finger stays down). */
    fun stickPress(right: Boolean, pressed: Boolean) {
        val name = if (right) RIGHT_THUMB else LEFT_THUMB
        if (pressed) pressIn(name) else pressOut(name)
    }

    private fun startTurbo(name: String) {
        if (turboTimers.containsKey(name)) return
        var on = true
        set(name, true)
        emit()
        fun tick() {
            turboTimers[name] = timers.after(TURBO_INTERVAL_MS) {
                on = !on
                set(name, on)
                emit()
                tick()
            }
        }
        tick()
    }

    private fun stopTurbo(name: String) {
        turboTimers.remove(name)?.cancel()
        set(name, false)
        emit()
    }

    // ---- macros ----

    private fun macroPressIn(name: String) {
        val config = macroConfigs[name]
        val steps = config?.macroSteps.orEmpty()
        if (steps.isEmpty()) return
        when {
            config?.turbo == true -> {
                clearMacro(name)
                loopRunning.add(name)
                turboMacros.add(name)
                onLooping(loopRunning.toSet())
                fun runTurbo() {
                    if (name !in loopRunning) return
                    val total = runSteps(name, steps)
                    if (total == 0L) {
                        clearMacro(name)
                        return
                    }
                    schedule(name, total) { runTurbo() }
                }
                runTurbo()
                buzz(MACRO_BUZZ_MS)
            }
            config?.macroLoopEnabled == true -> {
                if (name in loopRunning) {
                    clearMacro(name)
                    return
                }
                clearMacro(name)
                loopRunning.add(name)
                onLooping(loopRunning.toSet())
                val interval = GamepadLayout.normalizeLoopIntervalMs(config.macroLoopIntervalMs)
                fun runLoop() {
                    if (name !in loopRunning) return
                    val total = runSteps(name, steps)
                    if (total == 0L) {
                        clearMacro(name)
                        return
                    }
                    schedule(name, max(MIN_STEP_MS, total + interval)) { runLoop() }
                }
                runLoop()
            }
            else -> {
                clearMacro(name)
                runSteps(name, steps)
                buzz(MACRO_BUZZ_MS)
            }
        }
    }

    /** Schedules one pass of [steps]; returns its length in ms. */
    private fun runSteps(name: String, steps: List<com.xstreaming.gamepad.model.MacroStep>): Long {
        var at = 0L
        for (raw in steps) {
            val step = GamepadLayout.normalizeStep(raw)
            val duration = max(MIN_STEP_MS, step.durationMs.toLong())
            val waitAfter = max(0L, step.waitAfterMs.toLong())
            if (step.isStick) {
                val right = step.stick == "right"
                val x = step.x.toFloat().coerceIn(-1f, 1f)
                val y = step.y.toFloat().coerceIn(-1f, 1f)
                val stickKey = if (right) "right" else "left"
                schedule(name, at) {
                    macroSticks.getOrPut(name) { HashSet() }.add(stickKey)
                    setStick(right, x, y)
                    emit()
                }
                schedule(name, at + duration) {
                    macroSticks[name]?.remove(stickKey)
                    setStick(right, 0f, 0f)
                    emit()
                }
                at += duration + waitAfter
                continue
            }
            val stepButtons = step.buttons.filter { it in GamepadLayout.MACRO_ALLOWED_BUTTONS }
            if (stepButtons.isEmpty()) continue
            schedule(name, at) {
                val held = macroButtons.getOrPut(name) { HashSet() }
                for (b in stepButtons) {
                    held.add(b)
                    set(b, true)
                }
                emit()
            }
            schedule(name, at + duration) {
                for (b in stepButtons) {
                    macroButtons[name]?.remove(b)
                    set(b, false)
                }
                emit()
            }
            at += duration + waitAfter
        }
        return at
    }

    private fun schedule(name: String, delayMs: Long, block: () -> Unit) {
        val list = macroTimers.getOrPut(name) { ArrayList() }
        var handle: PadCancellable? = null
        handle = timers.after(delayMs) {
            handle?.let { macroTimers[name]?.remove(it) }
            block()
        }
        list.add(handle)
    }

    /** Stops [name]'s own run and lets go of what it holds; other macros keep going. */
    private fun clearMacro(name: String) {
        macroTimers.remove(name)?.toList()?.forEach { it.cancel() }
        val wasLooping = loopRunning.remove(name)
        turboMacros.remove(name)
        if (wasLooping) onLooping(loopRunning.toSet())
        var changed = false
        macroButtons.remove(name)?.forEach {
            set(it, false)
            changed = true
        }
        macroSticks.remove(name)?.forEach {
            setStick(it == "right", 0f, 0f)
            changed = true
        }
        if (changed) emit()
    }

    // ---- swipe-aim ----

    /** RN isSwipeAimActive: always, or while LT / LB / either is held. */
    fun isSwipeAimActive(): Boolean = when (swipe.activation) {
        4 -> true
        1 -> leftTrigger >= deadZone
        2 -> buttons and GamepadButtons.LEFT_SHOULDER != 0
        else -> leftTrigger >= deadZone || buttons and GamepadButtons.LEFT_SHOULDER != 0
    }

    /** One move of the aiming finger, in px (screen axes); scaled by the profile's sensitivity. */
    fun swipeMove(dx: Float, dy: Float) {
        if (!isSwipeAimActive()) return
        val sensitivity = swipe.sensitivity * SWIPE_SENSITIVITY_SCALE
        val acceleration = swipe.acceleration * SWIPE_ACCELERATION_SCALE
        val boost = if (acceleration > 0) 1f + acceleration * hypot(dx, dy) else 1f
        applyAim(dx * sensitivity * boost, dy * sensitivity * boost)
    }

    private fun applyAim(dx: Float, dy: Float) {
        rightX = shapeSwipeAim(dx)
        rightY = shapeSwipeAim(if (swipe.invertY) dy else -dy)
        emit()
        swipeReset?.cancel()
        swipeReset = timers.after(SWIPE_RECENTRE_MS) { swipeEnd() }
    }

    /** The aiming finger lifted (or stopped): recentre the right stick. */
    fun swipeEnd() {
        swipeReset?.cancel()
        swipeReset = null
        rightX = 0f
        rightY = 0f
        emit()
    }

    // ---- everything ----

    /**
     * The control rail or a dialog opened, or the window lost focus: lets go
     * of what fingers hold, since their release may never come, but keeps
     * toggle-hold latches and running loop / one-shot macros. RN left its
     * gpState alone when the rail opened, so an auto-run LT latch or a loop
     * macro carried on once the rail closed.
     */
    fun releaseHeld() {
        turboTimers.values.forEach { it.cancel() }
        turboTimers.clear()
        for (name in turboMacros.toList()) clearMacro(name)
        swipeReset?.cancel()
        swipeReset = null
        leftThumbRelease?.cancel()
        leftThumbRelease = null
        val keep = HashSet<String>()
        holdNames.filterTo(keep) { isOn(it) }
        macroButtons.values.forEach { keep.addAll(it) }
        var kept = 0
        for (name in keep) {
            if (name == "LeftTrigger" || name == "RightTrigger" || name == LEFT_THUMB) continue
            kept = kept or VirtualPadButtons.bit(name)
        }
        buttons = buttons and kept
        if ("LeftTrigger" !in keep) leftTrigger = 0f
        if ("RightTrigger" !in keep) rightTrigger = 0f
        if (LEFT_THUMB !in keep) manualLeftThumb = false
        val macroStickKeys = macroSticks.values.flatten().toSet()
        if ("left" !in macroStickKeys) setStick(false, 0f, 0f)
        if ("right" !in macroStickKeys) setStick(true, 0f, 0f)
        emit()
        notifyGate()
    }

    /** Lets go of everything (pad hidden, editor opened, screen closed). */
    fun reset() {
        turboTimers.values.forEach { it.cancel() }
        turboTimers.clear()
        for (name in macroTimers.keys.toList() + loopRunning.toList()) clearMacro(name)
        macroTimers.clear()
        macroButtons.clear()
        macroSticks.clear()
        if (loopRunning.isNotEmpty() || turboMacros.isNotEmpty()) {
            loopRunning.clear()
            turboMacros.clear()
            onLooping(emptySet())
        }
        swipeReset?.cancel()
        swipeReset = null
        leftThumbRelease?.cancel()
        leftThumbRelease = null
        buttons = 0
        leftTrigger = 0f
        rightTrigger = 0f
        leftX = 0f
        leftY = 0f
        rightX = 0f
        rightY = 0f
        manualLeftThumb = false
        emit()
        notifyGate()
    }

    private fun set(name: String, on: Boolean) {
        when (name) {
            "LeftTrigger" -> leftTrigger = if (on) 1f else 0f
            "RightTrigger" -> rightTrigger = if (on) 1f else 0f
            LEFT_THUMB -> manualLeftThumb = on
            else -> {
                val bit = VirtualPadButtons.bit(name)
                buttons = if (on) buttons or bit else buttons and bit.inv()
            }
        }
        if (name == "LeftTrigger" || name == "LeftShoulder") notifyGate()
    }

    private fun isOn(name: String): Boolean = when (name) {
        "LeftTrigger" -> leftTrigger > 0f
        "RightTrigger" -> rightTrigger > 0f
        LEFT_THUMB -> manualLeftThumb
        else -> buttons and VirtualPadButtons.bit(name) != 0
    }

    private fun setStick(right: Boolean, x: Float, y: Float) {
        if (right) {
            rightX = x
            rightY = y
        } else {
            leftX = x
            leftY = y
        }
    }

    private fun afterAimButton(name: String) {
        if (name == "LeftTrigger" || name == "LeftShoulder") notifyGate()
    }

    private fun notifyGate() {
        val gate = isSwipeAimActive()
        if (gate != lastGate) {
            lastGate = gate
            onSwipeGate(gate)
        }
    }

    private fun emit() {
        onFrame(frame())
        notifyLatched()
    }

    private fun notifyLatched() {
        val latched = holdNames.filterTo(HashSet()) { isOn(it) }
        if (latched != lastLatched) {
            lastLatched = latched
            onLatched(latched)
        }
    }

    private fun buzz(ms: Long) {
        if (vibration) haptic(ms)
    }

    companion object {
        const val LEFT_THUMB = "LeftThumb"
        const val RIGHT_THUMB = "RightThumb"
        const val TURBO_INTERVAL_MS = 60L
        const val LEFT_THUMB_RELEASE_MS = 50L
        const val PRESS_BUZZ_MS = 30L
        const val MACRO_BUZZ_MS = 20L
        const val MIN_STEP_MS = 30L
        const val SWIPE_RECENTRE_MS = 60L
        const val SWIPE_SENSITIVITY_SCALE = 0.0025f
        const val SWIPE_ACCELERATION_SCALE = 0.0003f

        /** Below this a game's own stick dead zone swallows the input. */
        const val SWIPE_DEADZONE_FLOOR = 0.2f

        /** RN shapeSwipeAim: any output is floored above a typical game dead zone. */
        fun shapeSwipeAim(value: Float): Float {
            val clamped = value.coerceIn(-1f, 1f)
            if (clamped == 0f) return 0f
            return sign(clamped) * (SWIPE_DEADZONE_FLOOR + (1 - SWIPE_DEADZONE_FLOOR) * abs(clamped))
        }
    }
}

/** The handle position and stick output of [StickTracker]. */
data class StickState(val x: Float, val y: Float, val handleX: Float, val handleY: Float) {
    companion object {
        val ZERO = StickState(0f, 0f, 0f, 0f)
    }
}

/**
 * Port of touchcontrols/AnalogStickView + TouchTracker: the first finger down
 * sets the stick's centre; the output is the direction box-normalised (so a
 * diagonal can reach 1 on both axes) times how far the finger is, up to
 * [radius] px.
 */
class StickTracker(var radius: Float) {
    private var pointer: Long? = null
    var centerX: Float = 0f
        private set
    var centerY: Float = 0f
        private set
    val active: Boolean get() = pointer != null
    var state: StickState = StickState.ZERO
        private set

    /** Returns the new state, or null when this finger is not the one driving the stick. */
    fun down(id: Long, x: Float, y: Float): StickState? {
        if (pointer != null) return null
        pointer = id
        centerX = x
        centerY = y
        state = StickState.ZERO
        return state
    }

    fun move(id: Long, x: Float, y: Float): StickState? {
        if (pointer != id || radius <= 0f) return null
        val dx = x - centerX
        val dy = y - centerY
        val length = hypot(dx, dy)
        state = if (length > 0f) {
            val strength = min(1f, length / radius)
            val nx = dx / length
            val ny = dy / length
            val box = max(abs(nx), abs(ny))
            StickState(nx / box * strength, ny / box * strength, nx * strength, ny * strength)
        } else {
            StickState.ZERO
        }
        return state
    }

    /** Returns true when the driving finger lifted (the stick recentres). */
    fun up(id: Long): Boolean {
        if (pointer != id) return false
        pointer = null
        state = StickState.ZERO
        return true
    }

    fun cancel(): Boolean {
        if (pointer == null) return false
        pointer = null
        state = StickState.ZERO
        return true
    }
}

/**
 * android.view.GestureDetector's double-tap test: the second finger lands
 * 40..[timeoutMs] ms after the first lifted and within [timeoutMs] ms of the
 * first landing, within [doubleTapSlop] px of it, and the first was a tap
 * (short, and never moved past [touchSlop]).
 */
class DoubleTapDetector(
    private val touchSlop: Float,
    private val doubleTapSlop: Float,
    private val timeoutMs: Long = 300L,
    private val minTimeMs: Long = 40L,
    private val longPressMs: Long = 500L,
) {
    private var downX = 0f
    private var downY = 0f
    private var downTime = -1L
    private var stillTap = false
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var lastUpTime = -1L
    private var lastTapDownTime = -1L
    private var lastWasTap = false

    /** A finger landed; true when it completes a double tap. */
    fun down(x: Float, y: Float, timeMs: Long): Boolean {
        val gap = timeMs - lastUpTime
        val near = hypot(x - lastTapX, y - lastTapY) < doubleTapSlop
        // GestureDetector posts its TAP message [timeoutMs] after the first DOWN:
        // a second DOWN after that is a new first tap, however short the gap.
        val inWindow = lastTapDownTime >= 0 && timeMs - lastTapDownTime <= timeoutMs
        val isDouble = lastWasTap && lastUpTime >= 0 && gap in minTimeMs..timeoutMs && near && inWindow
        downX = x
        downY = y
        downTime = timeMs
        stillTap = true
        if (isDouble) lastWasTap = false
        return isDouble
    }

    fun move(x: Float, y: Float) {
        if (hypot(x - downX, y - downY) > touchSlop) stillTap = false
    }

    fun up(timeMs: Long, completedDouble: Boolean) {
        lastWasTap = !completedDouble && stillTap && downTime >= 0 && timeMs - downTime <= longPressMs
        lastTapX = downX
        lastTapY = downY
        lastTapDownTime = downTime
        lastUpTime = timeMs
    }
}
