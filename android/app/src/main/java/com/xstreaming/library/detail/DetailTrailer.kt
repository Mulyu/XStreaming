package com.xstreaming.library.detail

import android.content.Context
import android.graphics.Matrix
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.xstreaming.core.diag.Diagnostics
import kotlin.math.max

/**
 * A muted trailer drawn centre-cropped into its box. Starts once [play] is first true, pauses when it
 * turns false, and reports [onFirstFrame] (the picture is really showing), [onEnded] (played once through)
 * and [onFailed] (no usable stream); the caller falls back to the slideshow on the last two.
 * Uses Media3 ExoPlayer: progressive files, HLS (fMP4 included) and DASH, which Steam's trailers need and
 * the platform MediaPlayer cannot play.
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

/** Owns one [ExoPlayer] and the [TextureView] it draws on; all calls come from the main thread. */
private class TrailerPlayer(
    private val url: String,
    private val onFirstFrame: () -> Unit,
    private val onEnded: () -> Unit,
    private val onFailed: () -> Unit,
) {
    private var view: TextureView? = null
    private var player: ExoPlayer? = null
    private var wantPlaying = false
    private var released = false
    private var videoW = 0
    private var videoH = 0
    private val host: String = runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()

    fun createView(context: Context): TextureView = TextureView(context).also { tv ->
        view = tv
        tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
        if (wantPlaying) ensurePlayer(context.applicationContext)
    }

    fun setPlaying(play: Boolean) {
        wantPlaying = play
        if (released) return
        val ctx = view?.context?.applicationContext
        if (play && ctx != null) ensurePlayer(ctx)
        player?.playWhenReady = play
    }

    private fun ensurePlayer(context: Context) {
        val tv = view
        if (player != null || released || tv == null) return
        Diagnostics.trace("trailer", "start host=$host")
        runCatching {
            val p = ExoPlayer.Builder(context).build()
            player = p
            p.volume = 0f
            p.repeatMode = Player.REPEAT_MODE_OFF
            p.setVideoTextureView(tv)
            p.addListener(object : Player.Listener {
                override fun onVideoSizeChanged(size: VideoSize) {
                    videoW = size.width
                    videoH = size.height
                    fit()
                }

                override fun onRenderedFirstFrame() {
                    Diagnostics.trace("trailer", "first frame host=$host")
                    onFirstFrame()
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) onEnded()
                }

                override fun onPlayerError(error: PlaybackException) {
                    // The error type and the host only: the URL itself can carry a token.
                    Diagnostics.trace("trailer", "failed host=$host ${error.errorCodeName} ${error.cause?.javaClass?.simpleName.orEmpty()}")
                    onFailed()
                }
            })
            p.setMediaItem(MediaItem.fromUri(url))
            p.playWhenReady = wantPlaying
            p.prepare()
        }.onFailure {
            Diagnostics.trace("trailer", "failed to start host=$host ${it.javaClass.simpleName}")
            onFailed()
        }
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
        runCatching { player?.release() }
        player = null
    }
}
