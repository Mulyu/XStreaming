package com.xstreaming.library.detail

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.max

/**
 * A muted trailer drawn centre-cropped into its box. Starts once [play] is first true, pauses when it
 * turns false, and reports [onFirstFrame] (the picture is really showing), [onEnded] (played once through)
 * and [onFailed] (no usable stream); the caller falls back to the slideshow on the last two.
 * Uses the platform [MediaPlayer], which plays progressive files and HLS (Steam's trailers).
 */
@Composable
internal fun TrailerSurface(
    url: String,
    play: Boolean,
    onFirstFrame: () -> Unit,
    onEnded: () -> Unit,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFrame by rememberUpdatedState(onFirstFrame)
    val ended by rememberUpdatedState(onEnded)
    val failed by rememberUpdatedState(onFailed)
    val holder = remember(url) {
        TrailerPlayer(url, onFirstFrame = { firstFrame() }, onEnded = { ended() }, onFailed = { failed() })
    }
    DisposableEffect(holder) { onDispose { holder.release() } }
    LaunchedEffect(holder, play) { holder.setPlaying(play) }
    AndroidView(factory = { ctx -> holder.createView(ctx) }, modifier = modifier)
}

/** Owns one [MediaPlayer] and the [TextureView] it draws on; all calls come from the main thread. */
private class TrailerPlayer(
    private val url: String,
    private val onFirstFrame: () -> Unit,
    private val onEnded: () -> Unit,
    private val onFailed: () -> Unit,
) {
    private var view: TextureView? = null
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var wantPlaying = false
    private var released = false
    private var videoW = 0
    private var videoH = 0

    fun createView(context: Context): TextureView = TextureView(context).also { tv ->
        view = tv
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                surface = Surface(st)
                if (wantPlaying) ensurePlayer()
                player?.setSurface(surface)
                fit()
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = fit()

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                runCatching { player?.setSurface(null) }
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
    }

    fun setPlaying(play: Boolean) {
        wantPlaying = play
        if (released) return
        if (play) {
            ensurePlayer()
            if (prepared) runCatching { player?.start() }
        } else if (prepared) {
            runCatching { player?.pause() }
        }
    }

    private fun ensurePlayer() {
        if (player != null || released || surface == null) return
        val p = MediaPlayer()
        player = p
        runCatching {
            p.setSurface(surface)
            p.setVolume(0f, 0f)
            p.setDataSource(url)
            p.setOnVideoSizeChangedListener { _, w, h ->
                videoW = w
                videoH = h
                fit()
            }
            p.setOnPreparedListener {
                prepared = true
                if (wantPlaying) runCatching { it.start() }
            }
            p.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onFirstFrame()
                false
            }
            p.setOnCompletionListener { onEnded() }
            p.setOnErrorListener { _, _, _ ->
                onFailed()
                true
            }
            p.prepareAsync()
        }.onFailure { onFailed() }
    }

    /** Centre-crop: scale the video to cover the view, as the still pictures do. */
    private fun fit() {
        val tv = view ?: return
        val vw = tv.width.toFloat()
        val vh = tv.height.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
        val scale = max(vw / videoW, vh / videoH)
        val m = Matrix()
        m.setScale(videoW * scale / vw, videoH * scale / vh, vw / 2f, vh / 2f)
        tv.setTransform(m)
    }

    fun release() {
        released = true
        prepared = false
        runCatching { player?.release() }
        player = null
        surface?.release()
        surface = null
    }
}
