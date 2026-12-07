@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)

package com.xstreaming.library.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.focus.onFocusChanged
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusBold
import com.xstreaming.library.RemoteImage
import kotlinx.coroutines.launch

/**
 * The row of small screenshots under the description. The one the hero is showing has the accent
 * border; choosing one (tap, or D-pad centre) jumps the hero there and opens the viewer.
 *
 * [itemModifier] lets the TV layout attach each thumbnail's focus requester and neighbours;
 * [onFocused] reports D-pad focus landing on a thumbnail (the TV hero follows it).
 */
@Composable
internal fun ThumbnailStrip(
    items: List<MediaItem>,
    selected: Int,
    onChoose: (Int) -> Unit,
    modifier: Modifier = Modifier,
    thumbWidth: androidx.compose.ui.unit.Dp = 132.dp,
    onFocused: ((Int) -> Unit)? = null,
    itemModifier: (Int) -> Modifier = { Modifier },
) {
    // A plain scrolling Row: a dozen small thumbnails, and every one must exist for D-pad focus to reach it.
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEachIndexed { i, item ->
            val shape = RoundedCornerShape(8.dp)
            val isSelected = i == selected
            Box(
                itemModifier(i)
                    .testTag("detail-thumb-$i")
                    .width(thumbWidth)
                    .aspectRatio(16f / 9f)
                    .tvFocusBold(shape)
                    .clip(shape)
                    .background(Palette.surfaceHigh)
                    .then(if (isSelected) Modifier.border(2.dp, Palette.accent, shape) else Modifier)
                    .onFocusChanged { if (it.isFocused) onFocused?.invoke(i) }
                    .clickable(role = Role.Button) { onChoose(i) },
            ) {
                RemoteImage(url = item.thumbUrl, modifier = Modifier.fillMaxSize(), maxPx = 360)
            }
        }
    }
}

/**
 * The full-screen screenshot viewer: swipe (or Left/Right on a remote or keyboard) between
 * slides, close with Back or the close button. [onPage] reports the page the user paged to.
 */
@Composable
internal fun ScreenshotViewer(
    items: List<MediaItem>,
    startIndex: Int,
    onPage: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val count = items.size
    if (count == 0) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val pager = rememberPagerState(initialPage = Slideshow.clamp(startIndex, count))
    val scope = rememberCoroutineScope()
    val closeFocus = remember { FocusRequester() }
    val guard = remember { OpenGuard() }

    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { onPage(it) }
    }
    LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }

    fun page(delta: Int) {
        scope.launch { pager.animateScrollToPage(DetailViewer.step(pager.currentPage, delta, count)) }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Palette.black)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) {
                        false
                    } else {
                        when (event.key) {
                            Key.DirectionLeft -> { page(-1); true }
                            Key.DirectionRight -> { page(1); true }
                            else -> OpenGuard.isConfirm(event.key) && guard.blocking()
                        }
                    }
                },
        ) {
            HorizontalPager(pageCount = count, state = pager, modifier = Modifier.fillMaxSize()) { p ->
                RemoteImage(
                    url = items[p].url,
                    modifier = Modifier.fillMaxSize(),
                    maxPx = 1920,
                    contentScale = ContentScale.Fit,
                )
            }
            if (count > 1) {
                ViewerArrow(
                    rotate = 180f,
                    label = stringResource(R.string.detail_prev),
                    onClick = { page(-1) },
                    modifier = Modifier.align(Alignment.CenterStart).padding(8.dp),
                )
                ViewerArrow(
                    rotate = 0f,
                    label = stringResource(R.string.detail_next),
                    onClick = { page(1) },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
                )
                Text(
                    stringResource(R.string.detail_screenshot_page, pager.currentPage + 1, count),
                    color = Palette.white,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .background(Palette.scrim.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .focusRequester(closeFocus)
                    .tvFocusBold(CircleShape)
                    .clip(CircleShape)
                    .background(Palette.scrim.copy(alpha = 0.6f))
                    .clickable(role = Role.Button) { if (!guard.blocking()) onClose() }
                    .padding(10.dp),
            ) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.library_close), tint = Palette.white)
            }
        }
    }
}

@Composable
private fun ViewerArrow(rotate: Float, label: String, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier
            .tvFocusBold(CircleShape)
            .clip(CircleShape)
            .background(Palette.scrim.copy(alpha = 0.55f))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(8.dp),
    ) {
        Icon(
            Icons.Filled.KeyboardArrowRight,
            contentDescription = label,
            tint = Palette.white,
            modifier = Modifier.rotate(rotate),
        )
    }
}
