package com.xstreaming.core.data

import android.content.Context
import com.xstreaming.settings.Settings
import com.xstreaming.settings.getSettings
import com.xstreaming.settings.saveSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Observable wrapper over settings/AppSettings.kt (the "user.settings" MMKV
 * blob shared with the RN app). Screens read [settings] and write through
 * [update]; never write the blob directly.
 */
class SettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val state = MutableStateFlow(getSettings(appContext))

    val settings: StateFlow<Settings> = state.asStateFlow()

    /** Re-read from storage (e.g. after the RN side or SettingsActivity wrote). */
    fun reload() {
        state.value = getSettings(appContext)
        com.xstreaming.core.ui.UiMode.set(state.value.uiMode)
    }

    fun update(transform: (Settings) -> Settings) {
        val next = transform(state.value)
        saveSettings(appContext, next)
        state.value = next
    }
}
