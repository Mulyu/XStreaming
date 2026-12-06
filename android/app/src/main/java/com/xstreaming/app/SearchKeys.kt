package com.xstreaming.app

import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * The TV remote's search / voice keys outside a stream (the RN
 * MainActivity's onSearchKeyPress): the Library or Store screen on show
 * opens its search box.
 */
object SearchKeys {
    private val presses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events: SharedFlow<Unit> = presses.asSharedFlow()

    fun isSearchKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_SEARCH ||
            keyCode == KeyEvent.KEYCODE_VOICE_ASSIST ||
            keyCode == KeyEvent.KEYCODE_ASSIST

    /** True when a screen took the press; otherwise the key goes on as usual. */
    fun press(): Boolean = presses.subscriptionCount.value > 0 && presses.tryEmit(Unit)
}
