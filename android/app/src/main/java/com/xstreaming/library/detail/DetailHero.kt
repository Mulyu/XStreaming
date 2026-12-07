package com.xstreaming.library.detail

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import com.xstreaming.core.ui.Palette
import com.xstreaming.library.RemoteImage
import com.xstreaming.library.RemoteImages

/** The longest side the hero decodes slides at: the phone's width, or a TV panel's. */
private const val PHONE_SLIDE_PX = 1280
private const val TV_SLIDE_PX = 1920

/** Zoom reached at the end of a slide ("Ken Burns"). */
private const val MAX_ZOOM = 0.06f

/**
 * The screenshot slideshow: crossfades between [items] by itself (about 4 s each, with a slow zoom),
 * stops when the screen is not resumed or scrolled away, when the system has animations off, or
 * once the user took over ([userTouched]). Without any screenshots it shows [fallbackUrl] still.
 * Only the current and the next slide are ever decoded.
 *
 * [content] draws over the picture (title, buttons); [showSegments] adds the story-style progress
 * bars along the top.
 */
@Composable
internal fun DetailHero(
    items: List<MediaItem>,
    fallbackUrl: String?,
    index: Int,
    userTouched: Boolean,
    isTv: Boolean,
    showSegments: Boolean,
    onIndexChange: (Int) -> Unit,
    onUserTouch: () -> Unit,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val count = items.size
    val current = Slideshow.clamp(index, count)
    val currentNow by rememberUpdatedState(current)
    val onOpenNow by rememberUpdatedState(onOpen)
    val onTouchNow by rememberUpdatedState(onUserTouch)
    val resumed = rememberResumed()
    val animationsOn = rememberAnimationsEnabled()
    var onScreen by remember { mutableStateOf(true) }
    val auto = Slideshow.autoAdvance(count, resumed, onScreen, userTouched, animationsOn)
    val maxPx = if (isTv) TV_SLIDE_PX else PHONE_SLIDE_PX

    val progress = remember { Animatable(0f) }
    val latestIndexChange by rememberUpdatedState(onIndexChange)
    LaunchedEffect(current, auto, count) {
        progress.snapTo(if (auto) 0f else 1f)
        if (auto) {
            progress.animateTo(1f, tween(Slideshow.SLIDE_MS, easing = LinearEasing))
            latestIndexChange(Slideshow.next(current, count))
        }
    }
    // Warm the next slide so the crossfade has something to fade to.
    val nextUrl = items.getOrNull(Slideshow.next(current, count))?.url
    LaunchedEffect(nextUrl, maxPx) {
        if (count > 1 && nextUrl != null) RemoteImages.load(nextUrl, maxPx)
    }

    Box(
        modifier
            .background(Palette.surface)
            .onGloballyPositioned { coords ->
                // Off screen once most of it has scrolled past the top.
                val bottom = coords.positionInWindow().y + coords.size.height
                onScreen = bottom > coords.size.height * 0.3f
            }
            .pointerInput(count) {
                detectTapGestures(onTap = { if (count > 0) onOpenNow(currentNow) })
            }
            .pointerInput(count) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (count > 1 && DetailViewer.isSwipe(total, 48f)) {
                            onTouchNow()
                            latestIndexChange(DetailViewer.step(currentNow, if (total < 0) 1 else -1, count))
                        }
                    },
                    onHorizontalDrag = { _, dx -> total += dx },
                )
            },
    ) {
        if (count == 0) {
            if (fallbackUrl != null) RemoteImage(url = fallbackUrl, modifier = Modifier.fillMaxSize(), maxPx = maxPx)
        } else {
            Crossfade(
                targetState = current,
                animationSpec = tween(if (animationsOn) 700 else 0),
                modifier = Modifier.fillMaxSize(),
            ) { slide ->
                RemoteImage(
                    url = items.getOrNull(slide)?.url,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (auto && slide == current) {
                                val scale = 1f + MAX_ZOOM * progress.value
                                scaleX = scale
                                scaleY = scale
                            }
                        },
                    maxPx = maxPx,
                )
            }
        }
        content()
        if (showSegments && count > 1) {
            StorySegments(
                count = count,
                current = current,
                progress = { progress.value },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/** One thin bar per slide: full for slides gone by, filling for the current one. */
@Composable
private fun StorySegments(count: Int, current: Int, progress: () -> Float, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(count) { segment ->
            Box(
                Modifier
                    .weight(1f)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Palette.white.copy(alpha = 0.3f))
                    .drawBehind {
                        val fill = Slideshow.segmentFill(segment, current, progress())
                        if (fill > 0f) drawRect(Palette.white.copy(alpha = 0.92f), size = Size(size.width * fill, size.height))
                    },
            )
        }
    }
}

/** The dark fade the title and buttons sit on. */
internal fun Modifier.heroFade(start: Float = 0.45f): Modifier =
    background(Brush.verticalGradient(start to Color.Transparent, 1f to Palette.bg))
