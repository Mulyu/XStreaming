@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)

package com.xstreaming.library.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.xstreaming.core.diag.Diagnostics
import kotlinx.coroutines.launch

/**
 * Writes one "tv-focus" diagnostics line each time focus lands on a new element, so a device log
 * shows where the D-pad actually went. The same element twice in a row within a couple of
 * seconds is dropped (focus re-notifies when a row recomposes).
 */
@Stable
internal class FocusTrace(
    private val sink: (String) -> Unit = { Diagnostics.trace("tv-focus", it) },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var last: String? = null
    private var lastAt = 0L

    fun hit(element: String) {
        val time = now()
        if (element == last && time - lastAt < REPEAT_WINDOW_MS) return
        last = element
        lastAt = time
        sink(element)
    }

    private companion object {
        const val REPEAT_WINDOW_MS = 2_000L
    }
}

/**
 * Swallows Enter / D-pad centre for a moment after the screen opens: a long press on the list
 * item that opened it keeps sending key events to whatever is focused here, and would press
 * Play before anyone saw the screen.
 */
@Stable
internal class OpenGuard(
    private val openedAt: Long = System.currentTimeMillis(),
    private val windowMs: Long = 600,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun blocking(): Boolean = now() - openedAt < windowMs

    companion object {
        fun isConfirm(key: Key): Boolean =
            key == Key.Enter || key == Key.DirectionCenter || key == Key.NumPadEnter || key == Key.ButtonA
    }
}

/** Drops confirm keys while [guard] is blocking (put on a container; previews run before the focused child). */
internal fun Modifier.swallowConfirmWhile(guard: OpenGuard): Modifier = onPreviewKeyEvent { event ->
    OpenGuard.isConfirm(event.key) && guard.blocking()
}

/** Writes "[name]" to [trace] when this element gains focus. */
internal fun Modifier.traceFocus(trace: FocusTrace?, name: String): Modifier =
    if (trace == null) this else onFocusChanged { if (it.isFocused) trace.hit(name) }

/** Scrolls the nearest scrollable parent so this element is on screen whenever it gets focus. */
internal fun Modifier.bringIntoViewOnFocus(): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    this
        .bringIntoViewRequester(requester)
        .onFocusChanged { if (it.isFocused) scope.launch { requester.bringIntoView() } }
}
