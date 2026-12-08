package com.xstreaming.stream.ui

import android.app.Activity
import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import com.xstreaming.input.AndroidGamepadReader
import com.xstreaming.input.GamepadControl
import com.xstreaming.input.GamepadFrameAssembler
import com.xstreaming.input.KeyInput
import com.xstreaming.input.PointerInput
import kotlin.math.roundToInt

/**
 * Physical input for the stream screen: gamepads (through S8's
 * [AndroidGamepadReader]), a physical keyboard and a mouse, which is
 * captured (View.requestPointerCapture) so the game gets relative motion.
 * Port of MainActivity's stream-time input handling and PhysicalInput.java.
 *
 * It wraps the Activity's [Window.Callback] so events are taken before the
 * view hierarchy (and Compose focus) sees them, but only while the game owns
 * input ([StreamController.inputActive]). With the control rail open, pad A
 * acts as select (DPAD_CENTER) and B / Menu close the rail; everything else
 * reaches the app as usual.
 *
 * Ctrl+Alt+Shift+Z releases (or takes back) the mouse; Ctrl+Alt+Shift+M
 * opens the control rail, as in the RN app. Main thread only.
 */
internal class StreamInputRouter(
    private val activity: Activity,
    private val controller: StreamController,
    bindings: Map<Int, GamepadControl>,
    deadZone: Float,
    coop: Boolean,
) {
    private val coopEnabled = coop
    private val assembler = GamepadFrameAssembler(bindings, deadZone, coop)
    private val reader = AndroidGamepadReader(assembler)
    private val handler = Handler(Looper.getMainLooper())
    private var callback: RouterCallback? = null
    private var captureView: View? = null
    private var installed = false

    private val pressedKeys = HashSet<Int>()
    private val swallowedKeys = HashSet<Int>()
    private val railCloseKeys = HashSet<Int>()
    private var userReleasedMouse = false
    private var mouseSeen = false
    private var mouseButtons = 0
    private var accX = 0f
    private var accY = 0f
    private var flushScheduled = false
    private var wasActive = false

    private val flush = Runnable {
        flushScheduled = false
        flushMove()
    }

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            publishPads()
            updateCapture()
        }
        override fun onInputDeviceChanged(deviceId: Int) = updateCapture()
        override fun onInputDeviceRemoved(deviceId: Int) {
            reader.onDeviceRemoved(deviceId)
            sendFrames()
            publishPads()
            updateCapture()
        }
    }

    fun setBindings(bindings: Map<Int, GamepadControl>) {
        assembler.bindings = bindings
    }

    fun setDeadZone(deadZone: Float) {
        assembler.deadZone = deadZone
    }

    fun install() {
        if (installed) return
        installed = true
        val window = activity.window
        val wrapped = RouterCallback(window.callback)
        callback = wrapped
        window.callback = wrapped
        (activity.getSystemService(Context.INPUT_SERVICE) as? InputManager)?.registerInputDeviceListener(deviceListener, handler)
        controller.onInputReset = { reset() }
        controller.onCyclePadSlot = { index -> cyclePadSlot(index) }
        publishPads()
        updateCapture()
    }

    /** Tells the rail which controllers are attached and which player each one drives (co-op only). */
    private fun publishPads() {
        if (!coopEnabled) return
        reader.syncDevices()
        val slots = assembler.slots()
        controller.railPads = reader.controllers().mapNotNull { (index, name) ->
            slots[index]?.let { RailPad(index, name, it) }
        }.sortedBy { it.slot }
    }

    /** The rail's slot button: the controller takes the next player slot, swapping with its holder. */
    private fun cyclePadSlot(controllerIndex: Int) {
        val current = assembler.ensureSlot(controllerIndex) ?: return
        assembler.assignSlot(controllerIndex, (current + 1) % GamepadFrameAssembler.MAX_COOP_PLAYERS)
        sendFrames()
        publishPads()
    }

    fun uninstall() {
        if (!installed) return
        installed = false
        reset()
        controller.onInputReset = null
        controller.onCyclePadSlot = null
        (activity.getSystemService(Context.INPUT_SERVICE) as? InputManager)?.unregisterInputDeviceListener(deviceListener)
        val window = activity.window
        val wrapped = callback
        if (wrapped != null && window.callback === wrapped) window.callback = wrapped.delegate
        callback = null
        captureView?.let { view ->
            if (view.hasPointerCapture()) view.releasePointerCapture()
            (view.parent as? android.view.ViewGroup)?.removeView(view)
        }
        captureView = null
        handler.removeCallbacksAndMessages(null)
    }

    /** Drops everything held (rail/dialog opened or closed): nothing may stay pressed. */
    fun reset() {
        assembler.reset()
        releaseKeysAndButtons()
        updateCapture()
    }

    /** Call when the game's input ownership may have changed (state, rail, dialogs, focus). */
    fun refresh() {
        val active = controller.inputActive
        if (active != wasActive) {
            wasActive = active
            if (!active) releaseKeysAndButtons()
        }
        updateCapture()
    }

    private fun sendFrames() {
        controller.onGamepadFrames(assembler.frames())
    }

    // ---- keys ----

    private fun handleKey(event: KeyEvent): Boolean? {
        val isPad = event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD
        if (!controller.inputActive) {
            if (isPad && controller.railOpen) return railKey(event)
            railCloseKeys.clear()
            return null
        }
        railCloseKeys.clear()
        if (isMouseSideButton(event)) return true
        if (isPad) {
            reader.onKeyEvent(event)
            sendFrames()
            return true
        }
        return physicalKey(event)
    }

    /**
     * Pad navigation inside the control rail. B / Menu close it on release,
     * but only when they were also pressed inside the rail: the Menu that was
     * held to open the rail must not close it again when let go.
     */
    private fun railKey(event: KeyEvent): Boolean? = when (event.keyCode) {
        KeyEvent.KEYCODE_BUTTON_A -> {
            val translated = KeyEvent(
                event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER,
                event.repeatCount, event.metaState, event.deviceId, event.scanCode, event.flags,
                InputDevice.SOURCE_DPAD,
            )
            callback?.delegate?.dispatchKeyEvent(translated) ?: false
        }
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BACK -> {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                railCloseKeys += event.keyCode
            } else if (event.action == KeyEvent.ACTION_UP && railCloseKeys.remove(event.keyCode)) {
                controller.closeRail()
            }
            true
        }
        else -> null
    }

    private fun physicalKey(event: KeyEvent): Boolean? {
        val keyCode = event.keyCode
        val down = when (event.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return null
        }
        if (keyCode in swallowedKeys) {
            if (!down) swallowedKeys.remove(keyCode)
            return true
        }
        if (!isPhysicalKeyboard(event)) return null
        if (!down) {
            if (pressedKeys.remove(keyCode)) {
                controller.onKey(KeyInput(keyCode, false))
                return true
            }
            return null
        }
        // The remote side does its own auto-repeat.
        if (event.repeatCount > 0) return if (keyCode in pressedKeys) true else null
        if (event.isCtrlPressed && event.isAltPressed && event.isShiftPressed &&
            (keyCode == KeyEvent.KEYCODE_Z || keyCode == KeyEvent.KEYCODE_M)
        ) {
            swallowedKeys += keyCode
            releaseKeysAndButtons()
            if (keyCode == KeyEvent.KEYCODE_Z) {
                userReleasedMouse = !userReleasedMouse
                updateCapture()
            } else {
                controller.openRail(byKeys = true)
            }
            return true
        }
        // Back, volume, power... keep their system behaviour.
        if (event.isSystem) return null
        pressedKeys += keyCode
        controller.onKey(KeyInput(keyCode, true))
        return true
    }

    private fun releaseKeysAndButtons() {
        flushMove()
        accX = 0f
        accY = 0f
        for (keyCode in pressedKeys.toList()) controller.onKeyRelease(keyCode)
        pressedKeys.clear()
        swallowedKeys.clear()
        if (mouseButtons != 0) {
            mouseButtons = 0
            controller.onPointerRelease()
        }
    }

    // ---- motion ----

    private fun handleMotion(event: MotionEvent): Boolean? {
        val padMotion = event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK ||
            event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD
        if (padMotion) {
            if (!controller.inputActive) return null
            reader.onMotionEvent(event)
            sendFrames()
            return true
        }
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) && !event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) {
            if (!controller.inputActive) return null
            if (!mouseSeen) {
                mouseSeen = true
                updateCapture()
            } else if (captureView?.hasPointerCapture() != true) {
                updateCapture()
            }
            if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
                controller.onPointer(PointerInput(buttons = mouseButtons, wheel = wheelUnits(event), wheelX = wheelUnitsX(event)))
                return true
            }
        }
        return null
    }

    private fun onCapturedPointer(event: MotionEvent): Boolean {
        if (!controller.inputActive) return true
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) return true
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            flushMove()
            controller.onPointer(PointerInput(buttons = mouseButtons, wheel = wheelUnits(event), wheelX = wheelUnitsX(event)))
            return true
        }
        // Each sample is its own delta: sum the batched history too.
        var dx = event.x
        var dy = event.y
        for (h in 0 until event.historySize) {
            dx += event.getHistoricalX(h)
            dy += event.getHistoricalY(h)
        }
        if (dx != 0f || dy != 0f) {
            accX += dx
            accY += dy
            if (!flushScheduled) {
                flushScheduled = true
                handler.postDelayed(flush, MOVE_FLUSH_DELAY_MS)
            }
        }
        val buttons = domButtons(event.buttonState)
        if (buttons != mouseButtons) {
            flushMove()
            mouseButtons = buttons
            controller.onPointer(PointerInput(buttons = buttons))
        }
        return true
    }

    private fun flushMove() {
        val ix = accX.roundToInt()
        val iy = accY.roundToInt()
        if (ix == 0 && iy == 0) return
        // Keep the sub-pixel remainder so slow movement isn't lost.
        accX -= ix
        accY -= iy
        controller.onPointer(PointerInput(dx = ix.toFloat(), dy = iy.toFloat(), buttons = mouseButtons))
    }

    // ---- pointer capture ----

    private fun updateCapture() {
        if (!installed) return
        val captured = captureView?.hasPointerCapture() == true
        val want = controller.inputActive && !userReleasedMouse && activity.hasWindowFocus() &&
            (captured || mouseSeen || hasMouse())
        if (want) {
            val view = ensureCaptureView()
            if (!view.hasPointerCapture()) {
                view.isFocusable = true
                view.isFocusableInTouchMode = true
                view.requestFocus()
                view.requestPointerCapture()
            }
            return
        }
        val view = captureView ?: return
        if (view.hasPointerCapture()) view.releasePointerCapture()
        if (view.isFocusable) {
            // Give the focus back so D-pad navigation doesn't start from an invisible view.
            view.clearFocus()
            view.isFocusable = false
            view.isFocusableInTouchMode = false
        }
    }

    private fun ensureCaptureView(): View {
        captureView?.let { return it }
        val view = View(activity)
        view.setOnCapturedPointerListener { _, event -> onCapturedPointer(event) }
        // Pointer capture goes to the focused view only: a 1px view of ours holds the focus.
        activity.addContentView(view, FrameLayout.LayoutParams(1, 1))
        captureView = view
        return view
    }

    private inner class RouterCallback(val delegate: Window.Callback) : Window.Callback by delegate {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean =
            handleKey(event) ?: delegate.dispatchKeyEvent(event)

        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
            handleMotion(event) ?: delegate.dispatchGenericMotionEvent(event)

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            delegate.onWindowFocusChanged(hasFocus)
            if (hasFocus) controller.onFocusGained() else controller.onFocusLost()
            updateCapture()
        }
    }

    companion object {
        const val MOVE_FLUSH_DELAY_MS = 8L

        /** One wheel notch is 120 units, as on Windows (RN handlePhysicalMouseWheel). */
        fun wheelUnits(event: MotionEvent): Float =
            (event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120f).roundToInt().toFloat()

        /** Horizontal wheel; positive to the right on both Android and Windows. */
        fun wheelUnitsX(event: MotionEvent): Float =
            (event.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120f).roundToInt().toFloat()

        fun domButtons(state: Int): Int {
            var bits = 0
            if (state and MotionEvent.BUTTON_PRIMARY != 0) bits = bits or MouseButtonBits.LEFT
            if (state and MotionEvent.BUTTON_SECONDARY != 0) bits = bits or MouseButtonBits.RIGHT
            if (state and MotionEvent.BUTTON_TERTIARY != 0) bits = bits or MouseButtonBits.MIDDLE
            if (state and MotionEvent.BUTTON_BACK != 0) bits = bits or MouseButtonBits.BACK
            if (state and MotionEvent.BUTTON_FORWARD != 0) bits = bits or MouseButtonBits.FORWARD
            return bits
        }

        /** A mouse, not a gamepad whose touchpad also reports a mouse source. */
        fun isMouseDevice(device: InputDevice?): Boolean {
            if (device == null || !device.supportsSource(InputDevice.SOURCE_MOUSE)) return false
            val sources = device.sources
            val padLike = sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
            return !padLike
        }

        fun hasMouse(): Boolean = InputDevice.getDeviceIds().any { isMouseDevice(InputDevice.getDevice(it)) }

        fun isPhysicalKeyboard(event: KeyEvent): Boolean {
            val device = event.device ?: return false
            if (device.isVirtual) return false
            if (event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) return false
            return device.sources and InputDevice.SOURCE_KEYBOARD == InputDevice.SOURCE_KEYBOARD &&
                device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        }

        /** A mouse's side buttons also arrive as BACK/FORWARD keys: keep them from the app. */
        fun isMouseSideButton(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_BACK && event.keyCode != KeyEvent.KEYCODE_FORWARD) return false
            if (event.isFromSource(InputDevice.SOURCE_MOUSE) || event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) return true
            return isMouseDevice(event.device)
        }
    }
}
