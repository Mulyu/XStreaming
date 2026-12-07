package com.xstreaming.stream.ui.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.opengl.GLES20
import android.util.Log
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import com.xstreaming.core.diag.Diagnostics
import com.xstreaming.webrtc.EglUtils
import com.xstreaming.fsr.FsrVideoProcessor
import com.xstreaming.stream.StreamSession
import com.xstreaming.stream.ui.ScreenPosition
import com.xstreaming.stream.ui.VideoFormat
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.RendererCommon
import org.webrtc.RendererCommon.ScalingType
import org.webrtc.SurfaceViewRenderer

/**
 * The stream's video, rendered through [SurfaceViewRenderer] with the FSR
 * upscaler ([FsrVideoProcessor]) as its OES drawer. Kotlin port of
 * com.oney.WebRTCModule.RTCFsrVideoView without React Native: the renderer
 * is a plain [org.webrtc.VideoSink] handed to [StreamSession.attachVideo]
 * instead of a track looked up by stream URL or NativeVideoTrackHolder id.
 *
 * Layout follows the "video_format" and "screen_position" settings exactly
 * as RTCFsrVideoView did: Stretch fills the box, Zoom crops to fill, a fixed
 * "W:H" letterboxes to that ratio, and the picture sits at the top, centre
 * or bottom of the free vertical space.
 *
 * Main thread only.
 */
class StreamVideoView(context: Context) : ViewGroup(context) {

    private val renderer = SurfaceViewRenderer(context)
    private val fsr = FsrVideoProcessor(context.applicationContext)
    private val layoutLock = Any()

    private var frameWidth = 0
    private var frameHeight = 0
    private var frameRotation = 0
    private var formatMode = MODE_AUTO
    private var formatAspect = 0f
    private var videoFormat = ""
    private var position = ScreenPosition.CENTER

    private var session: StreamSession? = null
    private var rendererReady = false
    private var sinkAttached = false

    @Volatile private var fsrEnabled = false
    @Volatile private var fsrSharpness = 2f
    private var fsrInitialized = false
    @Volatile private var frameSizeLogs = 0
    private var fallbackDrawer: GlRectDrawer? = null

    /** Called on the main thread with the decoded frame size (0x0 when cleared). */
    var onFrameSizeChanged: ((width: Int, height: Int) -> Unit)? = null

    /** Called on the main thread when the first frame of a new attachment is drawn. */
    var onFirstFrame: (() -> Unit)? = null

    private val events = object : RendererCommon.RendererEvents {
        override fun onFirstFrameRendered() {
            Diagnostics.log("stream", "video: first frame rendered")
            post {
                renderer.setBackgroundColor(Color.TRANSPARENT)
                onFirstFrame?.invoke()
            }
        }

        override fun onFrameResolutionChanged(videoWidth: Int, videoHeight: Int, rotation: Int) {
            var changed = false
            synchronized(layoutLock) {
                if (frameWidth != videoWidth || frameHeight != videoHeight || frameRotation != rotation) {
                    frameWidth = videoWidth
                    frameHeight = videoHeight
                    frameRotation = rotation
                    changed = true
                }
            }
            if (changed) {
                // Adaptive resolution can switch often: the first few sizes are enough for the log.
                if (frameSizeLogs++ < MAX_FRAME_SIZE_LOGS) {
                    Diagnostics.log("stream", "video: frame ${videoWidth}x$videoHeight rotation=$rotation")
                }
                post {
                    relayoutRenderer()
                    val (w, h) = displayedFrameSize()
                    onFrameSizeChanged?.invoke(w, h)
                }
            }
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        addView(renderer)
        renderer.setScalingType(ScalingType.SCALE_ASPECT_FIT)
        renderer.setMirror(false)
        // The video sits under the Compose overlays (rail, dialogs, touch pads).
        renderer.setZOrderMediaOverlay(false)
    }

    /** Shows [newSession]'s video (null to show nothing). */
    fun bind(newSession: StreamSession?) {
        if (newSession === session) return
        detachSink()
        if (newSession == null || session != null) clearPicture()
        session = newSession
        attachSink()
    }

    fun setVideoFormat(format: String?) {
        val normalized = format?.trim().orEmpty()
        if (normalized == videoFormat) return
        videoFormat = normalized
        synchronized(layoutLock) {
            when (normalized) {
                VideoFormat.AUTO -> { formatMode = MODE_AUTO; formatAspect = 0f }
                VideoFormat.STRETCH -> { formatMode = MODE_STRETCH; formatAspect = 0f }
                VideoFormat.ZOOM -> { formatMode = MODE_ZOOM; formatAspect = 0f }
                else -> {
                    val ratio = VideoFormat.aspectRatio(normalized)
                    formatMode = if (ratio > 0f) MODE_FIXED else MODE_AUTO
                    formatAspect = ratio
                }
            }
        }
        relayoutRenderer()
    }

    fun setScreenPosition(newPosition: ScreenPosition) {
        if (newPosition == position) return
        synchronized(layoutLock) { position = newPosition }
        relayoutRenderer()
    }

    fun setFsr(enabled: Boolean, sharpness: Float) {
        fsrEnabled = enabled
        fsrSharpness = sharpness
        fsr.setFsrEnabled(enabled)
        fsr.setSharpness(sharpness / 10f)
    }

    /** Decoded frame size after rotation, or 0x0 before the first frame. */
    fun displayedFrameSize(): Pair<Int, Int> = synchronized(layoutLock) {
        if (frameWidth <= 0 || frameHeight <= 0) 0 to 0
        else if (frameRotation % 180 == 0) frameWidth to frameHeight
        else frameHeight to frameWidth
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachSink()
    }

    override fun onDetachedFromWindow() {
        try {
            detachSink()
            releaseRenderer()
        } finally {
            super.onDetachedFromWindow()
        }
    }

    private fun attachSink() {
        val s = session ?: return
        if (sinkAttached || !ViewCompat.isAttachedToWindow(this)) return
        if (!ensureRenderer()) return
        runCatching { s.attachVideo(renderer) }.onFailure { Log.e(TAG, "attachVideo failed", it) }
        sinkAttached = true
        // A recreated surface has no reference frame until the next keyframe.
        runCatching { s.requestKeyframe() }
    }

    private fun detachSink() {
        val s = session
        if (sinkAttached && s != null) runCatching { s.detachVideo(renderer) }
        sinkAttached = false
    }

    private fun ensureRenderer(): Boolean {
        if (rendererReady) return true
        val egl: EglBase.Context = EglUtils.getRootEglBaseContext() ?: run {
            Log.e(TAG, "No shared EGL context; cannot render video")
            return false
        }
        frameSizeLogs = 0
        Diagnostics.trace("stream", "video: renderer init (shared EGL context, FSR drawer)")
        try {
            renderer.init(egl, events, EglBase.CONFIG_PLAIN, FsrDrawer())
        } catch (e: Exception) {
            Log.w(TAG, "FSR drawer init failed; using the default drawer", e)
            try {
                renderer.init(egl, events)
            } catch (e2: Exception) {
                Log.e(TAG, "Renderer init failed", e2)
                return false
            }
        }
        rendererReady = true
        clearPicture()
        return true
    }

    private fun releaseRenderer() {
        if (!rendererReady) return
        Diagnostics.log("stream", "video: renderer release")
        renderer.release()
        rendererReady = false
        synchronized(layoutLock) {
            frameWidth = 0
            frameHeight = 0
            frameRotation = 0
        }
        relayoutRenderer()
    }

    private fun clearPicture() {
        renderer.setBackgroundColor(Color.BLACK)
        if (rendererReady) renderer.clearImage()
    }

    @SuppressLint("WrongCall")
    private fun relayoutRenderer() {
        renderer.requestLayout()
        if (!isInLayout) onLayout(false, left, top, right, bottom)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        renderer.measure(
            MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.AT_MOST),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        val height = b - t
        var left = 0
        var top = 0
        var right = 0
        var bottom = 0
        if (width > 0 && height > 0) {
            val fw: Int
            val fh: Int
            val rot: Int
            val mode: Int
            val fixedAspect: Float
            val pos: ScreenPosition
            synchronized(layoutLock) {
                fw = frameWidth; fh = frameHeight; rot = frameRotation
                mode = formatMode; fixedAspect = formatAspect; pos = position
            }
            if (mode == MODE_STRETCH) {
                right = width
                bottom = height
            } else if (fw > 0 && fh > 0) {
                val frameAspect = if (rot % 180 == 0) fw / fh.toFloat() else fh / fw.toFloat()
                val target = if (mode == MODE_FIXED) fixedAspect else frameAspect
                val scaling = if (mode == MODE_ZOOM) ScalingType.SCALE_ASPECT_FILL else ScalingType.SCALE_ASPECT_FIT
                val size = RendererCommon.getDisplaySize(scaling, target, width, height)
                val verticalSpace = height - size.y
                left = (width - size.x) / 2
                top = when (pos) {
                    ScreenPosition.TOP -> 0
                    ScreenPosition.BOTTOM -> verticalSpace
                    ScreenPosition.CENTER -> verticalSpace / 2
                }
                right = left + size.x
                bottom = top + size.y
            }
        }
        renderer.layout(left, top, right, bottom)
        applyLayoutAspect(right - left, bottom - top)
    }

    /**
     * SurfaceViewRenderer crops the frame to its own layout aspect. For
     * Stretch and fixed ratios the picture must instead be squeezed, so the
     * renderer is told the frame's own aspect (RTCFsrVideoView's
     * EglRenderer#setLayoutAspectRatio override).
     */
    private fun applyLayoutAspect(layoutWidth: Int, layoutHeight: Int) {
        var aspect = if (layoutWidth > 0 && layoutHeight > 0) layoutWidth / layoutHeight.toFloat() else 0f
        val mode: Int
        val fw: Int
        val fh: Int
        val rot: Int
        synchronized(layoutLock) { mode = formatMode; fw = frameWidth; fh = frameHeight; rot = frameRotation }
        if (mode == MODE_STRETCH || mode == MODE_FIXED) {
            aspect = if (fw > 0 && fh > 0) (if (rot % 180 == 0) fw / fh.toFloat() else fh / fw.toFloat()) else 0f
        }
        eglRenderer()?.let { runCatching { it.setLayoutAspectRatio(aspect) } }
    }

    private fun eglRenderer(): EglRenderer? {
        if (layoutAspectUnavailable) return null
        return try {
            val field = eglRendererField ?: SurfaceViewRenderer::class.java.getDeclaredField("eglRenderer")
                .also { it.isAccessible = true; eglRendererField = it }
            field.get(renderer) as? EglRenderer
        } catch (t: Throwable) {
            layoutAspectUnavailable = true
            Log.w(TAG, "Cannot override the renderer's layout aspect", t)
            null
        }
    }

    /** Draws OES frames through FSR; everything else (and any FSR failure) through GlRectDrawer. Render thread. */
    private inner class FsrDrawer : RendererCommon.GlDrawer {
        override fun drawOes(
            oesTextureId: Int,
            texMatrix: FloatArray,
            frameWidth: Int,
            frameHeight: Int,
            viewportX: Int,
            viewportY: Int,
            viewportWidth: Int,
            viewportHeight: Int,
        ) {
            if (!fsrEnabled || oesTextureId == 0) {
                fallback().drawOes(oesTextureId, texMatrix, frameWidth, frameHeight, viewportX, viewportY, viewportWidth, viewportHeight)
                return
            }
            try {
                if (viewportWidth > 0 && viewportHeight > 0) {
                    GLES20.glViewport(viewportX, viewportY, viewportWidth, viewportHeight)
                }
                ensureFsrInitialized()
                fsr.setSharpness(fsrSharpness / 10f)
                if (viewportWidth > 0 && viewportHeight > 0) {
                    fsr.setSurfaceSize(viewportWidth, viewportHeight)
                } else if (frameWidth > 0 && frameHeight > 0) {
                    fsr.setSurfaceSize(frameWidth, frameHeight)
                }
                val drawn = fsr.draw(oesTextureId, System.nanoTime() / 1000, frameWidth, frameHeight, texMatrix)
                if (!drawn) {
                    fallback().drawOes(oesTextureId, texMatrix, frameWidth, frameHeight, viewportX, viewportY, viewportWidth, viewportHeight)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "FSR draw failed; using the default drawer", t)
                fallback().drawOes(oesTextureId, texMatrix, frameWidth, frameHeight, viewportX, viewportY, viewportWidth, viewportHeight)
            }
        }

        override fun drawRgb(
            textureId: Int,
            texMatrix: FloatArray,
            frameWidth: Int,
            frameHeight: Int,
            viewportX: Int,
            viewportY: Int,
            viewportWidth: Int,
            viewportHeight: Int,
        ) = fallback().drawRgb(textureId, texMatrix, frameWidth, frameHeight, viewportX, viewportY, viewportWidth, viewportHeight)

        override fun drawYuv(
            yuvTextures: IntArray,
            texMatrix: FloatArray,
            frameWidth: Int,
            frameHeight: Int,
            viewportX: Int,
            viewportY: Int,
            viewportWidth: Int,
            viewportHeight: Int,
        ) = fallback().drawYuv(yuvTextures, texMatrix, frameWidth, frameHeight, viewportX, viewportY, viewportWidth, viewportHeight)

        override fun release() {
            if (fsrInitialized) {
                runCatching { fsr.release() }
                fsrInitialized = false
            }
            fallbackDrawer?.let { runCatching { it.release() } }
            fallbackDrawer = null
        }

        private fun fallback(): GlRectDrawer = fallbackDrawer ?: GlRectDrawer().also { fallbackDrawer = it }

        private fun ensureFsrInitialized() {
            if (fsrInitialized) return
            val (major, minor) = parseGlVersion(GLES20.glGetString(GLES20.GL_VERSION))
            fsr.initialize(major, minor, GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty())
            fsr.setFsrEnabled(fsrEnabled)
            fsr.setSharpness(fsrSharpness / 10f)
            fsrInitialized = true
        }
    }

    companion object {
        private const val TAG = "StreamVideoView"
        private const val MAX_FRAME_SIZE_LOGS = 5
        private const val MODE_AUTO = 0
        private const val MODE_STRETCH = 1
        private const val MODE_ZOOM = 2
        private const val MODE_FIXED = 3

        private var eglRendererField: java.lang.reflect.Field? = null
        private var layoutAspectUnavailable = false

        /** "OpenGL ES 3.2 v1.r32" -> (3, 2); (2, 0) when unreadable. */
        fun parseGlVersion(version: String?): Pair<Int, Int> {
            val parts = version?.replace("OpenGL ES", "")?.trim()?.split(' ', '.') ?: return 2 to 0
            val major = parts.getOrNull(0)?.toIntOrNull() ?: 2
            val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
            return major to minor
        }
    }
}
