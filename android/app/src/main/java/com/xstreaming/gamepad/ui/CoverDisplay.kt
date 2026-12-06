package com.xstreaming.gamepad.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.window.area.WindowAreaCapability
import androidx.window.area.WindowAreaController
import androidx.window.area.WindowAreaInfo
import androidx.window.area.WindowAreaPresentationSessionCallback
import androidx.window.area.WindowAreaSessionPresenter
import androidx.window.core.ExperimentalWindowApi
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.gamepad.model.CoverButton
import com.xstreaming.gamepad.model.GamepadProfileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

/**
 * Port of CoverDisplayModule + pages/cover-screen: shows the cover buttons on
 * a foldable's outer display while the inner display stays on, through
 * Jetpack WindowManager's dual-screen present mode
 * (WindowAreaController.presentContentOnWindowArea). Touches on the cover go
 * to [CoverGamepadBus], which the stream screen wires to its virtual pad.
 *
 * App-wide singleton like the RN module; main thread only.
 */
@OptIn(ExperimentalWindowApi::class)
object CoverDisplay {
    /** Present-mode status (RN AVAILABLE / UNAVAILABLE / ACTIVE / UNSUPPORTED). */
    enum class Status { UNSUPPORTED, UNAVAILABLE, AVAILABLE, ACTIVE }

    private val presentOp = WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _status = MutableStateFlow(Status.UNSUPPORTED)

    /** Follows the device being opened / closed. Call [watch] first. */
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _presented = MutableStateFlow(false)

    /** The cover is showing our content now. */
    val presented: StateFlow<Boolean> = _presented.asStateFlow()

    private var controller: WindowAreaController? = null
    private var watchJob: Job? = null
    private var infos: List<WindowAreaInfo> = emptyList()
    private var presenter: WindowAreaSessionPresenter? = null
    private var view: CoverScreenView? = null
    private var requested = false
    private var dismissRequested = false

    private fun controllerOrNull(): WindowAreaController? {
        controller?.let { return it }
        val created = try {
            WindowAreaController.getOrCreate()
        } catch (_: Throwable) {
            null
        }
        controller = created
        return created
    }

    /** Starts following present-mode status (idempotent). */
    fun watch() {
        if (watchJob != null) return
        val c = controllerOrNull() ?: return
        watchJob = scope.launch {
            try {
                c.windowAreaInfos.collect { list ->
                    infos = list
                    _status.value = statusOf(list)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun statusOf(list: List<WindowAreaInfo>): Status =
        when (list.asSequence().mapNotNull { it.getCapability(presentOp) }.firstOrNull()?.status) {
            WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE -> Status.AVAILABLE
            WindowAreaCapability.Status.WINDOW_AREA_STATUS_UNAVAILABLE -> Status.UNAVAILABLE
            WindowAreaCapability.Status.WINDOW_AREA_STATUS_ACTIVE -> Status.ACTIVE
            else -> Status.UNSUPPORTED
        }

    /** Shows the cover buttons on the outer display, if present mode is available now. */
    fun present(activity: Activity) {
        watch()
        val c = controllerOrNull() ?: return
        if (presenter != null || requested) {
            dismissRequested = false
            return
        }
        requested = true
        dismissRequested = false
        scope.launch {
            val list = infos.ifEmpty {
                try {
                    c.windowAreaInfos.firstOrNull() ?: emptyList()
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            val info = list.firstOrNull {
                it.getCapability(presentOp)?.status == WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE
            }
            if (info == null || dismissRequested || activity.isFinishing) {
                requested = false
                return@launch
            }
            try {
                c.presentContentOnWindowArea(
                    info.token,
                    activity,
                    ContextCompat.getMainExecutor(activity),
                    callback,
                )
            } catch (_: Throwable) {
                requested = false
            }
        }
    }

    /** Closes the cover session (no-op when nothing is shown). */
    fun dismiss() {
        if (requested && presenter == null) dismissRequested = true
        val session = presenter
        ended()
        try {
            session?.close()
        } catch (_: Throwable) {
        }
    }

    private val callback = object : WindowAreaPresentationSessionCallback {
        override fun onSessionStarted(session: WindowAreaSessionPresenter) {
            requested = false
            if (dismissRequested) {
                dismissRequested = false
                try {
                    session.close()
                } catch (_: Throwable) {
                }
                return
            }
            presenter = session
            val content = CoverScreenView(session.context)
            view = content
            try {
                session.setContentView(content)
                _presented.value = true
            } catch (_: Throwable) {
                dismiss()
            }
        }

        override fun onSessionEnded(t: Throwable?) {
            requested = false
            ended()
        }

        override fun onContainerVisibilityChanged(isVisible: Boolean) = Unit
    }

    private fun ended() {
        view?.releaseAll()
        view = null
        presenter = null
        _presented.value = false
    }
}

/**
 * Port of pages/cover-screen: the idle brand text, or, while a game is live,
 * the profile's cover buttons. Hit-tests every pointer itself, so several
 * buttons can be held at once and the inner display's touches never cancel
 * a held cover button (each display gets its own touch stream).
 */
@SuppressLint("ViewConstructor")
internal class CoverScreenView(context: Context) : View(context) {
    private var scope: CoroutineScope? = null
    private var active = CoverGamepadBus.active.value
    private var layout: List<CoverButton> = CoverGamepadBus.layout.value
    private val pressed = LinkedHashSet<String>()
    private val rect = RectF()

    private val idleText = context.getString(R.string.gamepad_cover_idle)
    private val brand = context.getString(R.string.app_name)

    private val bgPaint = Paint().apply { color = Palette.bg.toArgb() }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(22f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(22f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = Palette.accent.toArgb()
        letterSpacing = 0.05f
    }
    private val idlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(13f)
        color = Palette.textSoft.toArgb()
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private fun shownLayout(): List<CoverButton> =
        layout.ifEmpty { GamepadProfileStore.defaultCoverLayout() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch {
            CoverGamepadBus.active.collect {
                active = it
                if (!it) releaseAll()
                invalidate()
            }
        }
        s.launch {
            CoverGamepadBus.layout.collect {
                layout = it
                invalidate()
            }
        }
    }

    override fun onDetachedFromWindow() {
        releaseAll()
        scope?.cancel()
        scope = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        if (!active) {
            val cx = width / 2f
            val cy = height / 2f
            canvas.drawText(brand, cx, cy, brandPaint)
            canvas.drawText(idleText, cx, cy + dp(8f) + idlePaint.textSize, idlePaint)
            return
        }
        val radius = dp(16f)
        for (b in shownLayout()) {
            if (!b.show || width == 0) continue
            buttonRect(b)
            val down = b.name in pressed
            fillPaint.color = if (down) Palette.accent.copy(alpha = 0.28f).toArgb() else Color.White.copy(alpha = 0.08f).toArgb()
            strokePaint.color = if (down) Palette.accent.toArgb() else Color.White.copy(alpha = 0.18f).toArgb()
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            canvas.drawRoundRect(rect, radius, radius, strokePaint)
            labelPaint.color = if (down) Palette.white.toArgb() else Palette.text.toArgb()
            val baseline = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
            canvas.drawText(b.label, rect.centerX(), baseline, labelPaint)
        }
    }

    /** Square side is a fraction of the width (RN `size * width`). */
    private fun buttonRect(b: CoverButton) {
        val left = (b.x * width).toFloat()
        val top = (b.y * height).toFloat()
        val side = (b.size * width).toFloat()
        rect.set(left, top, left + side, top + side)
    }

    private fun hitTest(px: Float, py: Float): String? {
        for (b in shownLayout()) {
            if (!b.show) continue
            buttonRect(b)
            if (px >= rect.left && px <= rect.right && py >= rect.top && py <= rect.bottom) return b.name
        }
        return null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val now = LinkedHashSet<String>()
        val action = event.actionMasked
        if (active && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            val lifted = if (action == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
            for (i in 0 until event.pointerCount) {
                if (i == lifted) continue
                hitTest(event.getX(i), event.getY(i))?.let { now.add(it) }
            }
        }
        update(now)
        return true
    }

    private fun update(now: Set<String>) {
        if (now == pressed) return
        for (name in now) if (name !in pressed) CoverGamepadBus.pressIn(name)
        for (name in pressed.toList()) if (name !in now) CoverGamepadBus.pressOut(name)
        pressed.clear()
        pressed.addAll(now)
        invalidate()
    }

    /** Lets go of every held cover button (session ended or the game stopped). */
    fun releaseAll() = update(emptySet())
}
