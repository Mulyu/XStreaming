package com.xstreaming.core.ui

import android.content.Context
import com.xstreaming.settings.getSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's phone/TV layout choice (Settings > Common > "UI mode"). It is the one place the app
 * decides "is this a TV": [Context.isTelevision] and [rememberIsTelevision] both go through
 * [resolve], so every screen and non-Compose caller (e.g. the stream controller's TV background
 * teardown) follows the override.
 *
 * Needed because a TV can't easily send logs: the TV layout can be run on a phone to reproduce TV
 * problems, and the phone layout forced on a TV.
 */
object UiMode {
    const val AUTO = "auto"
    const val PHONE = "phone"
    const val TV = "tv"

    /** The stored `ui_mode` values the setting row offers. */
    val values = listOf(AUTO, PHONE, TV)

    private val state = MutableStateFlow<String?>(null)

    /** The current mode once loaded from storage or set by saving the settings. */
    val mode: StateFlow<String?> = state.asStateFlow()

    /** Pure: [mode] ("auto" or anything unknown follows the device). */
    fun resolve(mode: String?, deviceIsTelevision: Boolean): Boolean = when (mode) {
        PHONE -> false
        TV -> true
        else -> deviceIsTelevision
    }

    /** Called when the settings are saved or reset, so a change applies right away. */
    fun set(mode: String) {
        state.value = normalize(mode)
    }

    /** The mode in force; reads the stored setting once, the first time it is needed. */
    fun current(context: Context): String {
        state.value?.let { return it }
        // A failed read is not remembered (the next call retries), so a stored choice is not lost.
        val stored = runCatching { getSettings(context.applicationContext).uiMode }.getOrNull()
            ?: return AUTO
        val loaded = normalize(stored)
        // A concurrent set() wins over the stored value read here.
        state.compareAndSet(null, loaded)
        return state.value ?: loaded
    }

    /** Tests only: forget the loaded mode so the next read comes from storage again. */
    internal fun resetForTest() {
        state.value = null
    }

    private fun normalize(mode: String?): String = if (mode == PHONE || mode == TV) mode else AUTO
}
