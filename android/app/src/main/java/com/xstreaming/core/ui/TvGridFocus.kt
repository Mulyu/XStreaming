package com.xstreaming.core.ui

import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.xstreaming.core.diag.Diagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * D-pad up/down through a [androidx.compose.foundation.lazy.grid.LazyVerticalGrid]. Compose 1.4's
 * focus search only sees the items that are composed, so from the last visible row Down finds
 * nothing: focus stops and the grid never scrolls. This scrolls one row toward the next item,
 * waits for it to be composed, then moves focus to it. Items that are already on screen are left
 * to the normal focus traversal.
 *
 * Put [item] on every grid item (before the item's own focus visuals/clickable); [columns] and
 * [count] must be the grid's current column count and item count.
 */
@OptIn(ExperimentalFoundationApi::class)
class TvGridFocus internal constructor(
    private val state: LazyGridState,
    private val scope: CoroutineScope,
) {
    internal var columns: Int = 1
    internal var count: Int = 0
    private val requesters = HashMap<Int, FocusRequester>()

    // Held-down keys repeat faster than a row scrolls: one move at a time.
    private var moving = false

    /** The modifier of the grid item at [index]. */
    @Composable
    fun item(index: Int): Modifier {
        val requester = remember(index) { FocusRequester() }
        // Only drop our own entry: another item may already have taken this index over.
        DisposableEffect(index, requester) {
            requesters[index] = requester
            onDispose { if (requesters[index] === requester) requesters.remove(index) }
        }
        return remember(index, requester) {
            Modifier
                .focusRequester(requester)
                .onPreviewKeyEvent { event -> onKey(index, event) }
        }
    }

    private fun onKey(index: Int, event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val direction = when (event.nativeKeyEvent.keyCode) {
            NativeKeyEvent.KEYCODE_DPAD_DOWN -> 1
            NativeKeyEvent.KEYCODE_DPAD_UP -> -1
            else -> return false
        }
        if (event.nativeKeyEvent.metaState != 0) return false
        val target = TvGridFocusLogic.target(index, direction, columns, count) ?: return false
        val visible = state.layoutInfo.visibleItemsInfo
        // On screen: the normal traversal handles it.
        if (visible.any { it.index == target }) return false
        // Swallow the key's other phases too, or the repeat would reach the stalled search.
        if (event.type != KeyEventType.KeyDown) return true
        if (moving) return true
        moving = true
        scope.launch {
            try {
                reveal(index, target, direction)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                Diagnostics.logError("tv-grid-focus from=$index to=$target", e)
            } finally {
                moving = false
            }
        }
        return true
    }

    private suspend fun reveal(from: Int, target: Int, direction: Int) {
        val current = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == from }
        if (current != null && current.size.height > 0) {
            state.animateScrollBy(direction * current.size.height.toFloat())
        } else {
            state.animateScrollToItem(target)
        }
        val shown = withTimeoutOrNull(REVEAL_TIMEOUT_MS) {
            snapshotFlow { state.layoutInfo.visibleItemsInfo.any { it.index == target } }.first { it }
        }
        if (shown == null) {
            // Still not composed (a very tall item?): jump to it.
            state.scrollToItem(target)
        }
        // The item was just composed; its requester registers and its focus target attaches over
        // the next frame or two.
        var attempts = 0
        while (attempts < FOCUS_ATTEMPTS) {
            val requester = requesters[target]
            if (requester != null) {
                val result = runCatching { requester.requestFocus() }
                if (result.isSuccess) return
                if (attempts == FOCUS_ATTEMPTS - 1) {
                    result.exceptionOrNull()?.let { Diagnostics.logError("tv-grid-focus request $target", it) }
                }
            }
            attempts++
            withFrameNanos { }
        }
        Diagnostics.log("tv-grid-focus", "gave up focusing $target (count=$count)")
    }

    private companion object {
        const val REVEAL_TIMEOUT_MS = 600L
        const val FOCUS_ATTEMPTS = 4
    }
}

internal object TvGridFocusLogic {
    /**
     * The item a D-pad press moves to from [index]: one row down/up, or the last item when the
     * row below is shorter than this column. Null when there is no row that way.
     */
    fun target(index: Int, direction: Int, columns: Int, count: Int): Int? {
        if (columns < 1 || index !in 0 until count) return null
        return if (direction > 0) {
            val next = index + columns
            when {
                next < count -> next
                index / columns < (count - 1) / columns -> count - 1
                else -> null
            }
        } else {
            (index - columns).takeIf { it >= 0 }
        }
    }
}

@Composable
fun rememberTvGridFocus(state: LazyGridState, columns: Int, count: Int): TvGridFocus {
    val scope = rememberCoroutineScope()
    val focus = remember(state) { TvGridFocus(state, scope) }
    focus.columns = columns
    focus.count = count
    return focus
}
