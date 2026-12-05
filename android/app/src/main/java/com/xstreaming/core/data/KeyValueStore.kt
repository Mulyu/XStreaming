package com.xstreaming.core.data

import android.content.Context
import com.xstreaming.settings.NativeSettingsStore
import com.xstreaming.settings.ensureMmkvInitialized

/**
 * String key/value storage shared with the RN app.
 *
 * While RN is still the prod UI, both sides must read and write the *same*
 * MMKV instance ("mmkv.default" under filesDir/mmkv) through the one
 * reactnativemmkv.so already in the process -- see NativeSettingsStore.kt for
 * why a second, independent MMKV dependency would not be safe. So the only
 * implementation for now goes through that JNI bridge.
 *
 * At cutover (S12) the implementation switches to com.tencent:mmkv on the
 * same root directory and instance id; callers don't change. Never change a
 * key name or the JSON shape stored under it: existing users' data lives there.
 */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class MmkvKeyValueStore(context: Context) : KeyValueStore {
    private val appContext = context.applicationContext

    private fun ready() = ensureMmkvInitialized(appContext)

    override fun getString(key: String): String? {
        ready()
        return NativeSettingsStore.nativeGetMmkvString(key)
    }

    override fun putString(key: String, value: String) {
        ready()
        NativeSettingsStore.nativeSetMmkvString(key, value)
    }

    override fun remove(key: String) {
        ready()
        NativeSettingsStore.nativeRemoveMmkvKey(key)
    }
}

/** In-memory store for JVM unit tests and previews. */
class InMemoryKeyValueStore : KeyValueStore {
    private val map = HashMap<String, String>()
    override fun getString(key: String): String? = synchronized(map) { map[key] }
    override fun putString(key: String, value: String) = synchronized(map) { map[key] = value }
    override fun remove(key: String) {
        synchronized(map) { map.remove(key) }
    }
}
