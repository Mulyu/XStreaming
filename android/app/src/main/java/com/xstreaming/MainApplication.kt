package com.xstreaming

import android.app.Application
import com.xstreaming.core.data.MmkvKeyValueStore

/**
 * The app process. Kept under its old name (manifest android:name
 * ".MainApplication") from the React Native app it replaced.
 */
class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.xstreaming.core.diag.Diagnostics.install(this)
        // Open the shared MMKV store before any screen, widget or service reads it.
        MmkvKeyValueStore.initialize(this)
        // Load the phone/TV layout choice now so the first composition doesn't read storage.
        com.xstreaming.core.ui.UiMode.current(this)
        com.xstreaming.library.RemoteImages.install(cacheDir)
    }
}
