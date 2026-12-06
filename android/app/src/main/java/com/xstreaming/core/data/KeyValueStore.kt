package com.xstreaming.core.data

import android.content.Context
import com.tencent.mmkv.MMKV
import com.tencent.mmkv.MMKVLogLevel

/**
 * String key/value storage: the MMKV store the React Native app wrote
 * ("mmkv.default" under filesDir/mmkv), now opened with com.tencent:mmkv.
 * Existing users' data lives there, so never change a key name or the JSON
 * shape stored under it.
 */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)

    /** A boolean the RN app stored with storage.set(key, bool); null when absent. */
    fun getBoolean(key: String): Boolean? = null
    fun putBoolean(key: String, value: Boolean) = Unit
}

class MmkvKeyValueStore(context: Context) : KeyValueStore {
    init {
        initialize(context)
    }

    override fun getString(key: String): String? = MmkvDefault.getString(key)

    override fun putString(key: String, value: String) = MmkvDefault.putString(key, value)

    override fun remove(key: String) = MmkvDefault.remove(key)

    override fun getBoolean(key: String): Boolean? = MmkvDefault.getBoolean(key)

    override fun putBoolean(key: String, value: Boolean) = MmkvDefault.putBoolean(key, value)

    companion object {
        /** Opens the store; cheap after the first call in the process. */
        @JvmStatic
        fun initialize(context: Context) = MmkvDefault.initialize(context)
    }
}

/**
 * The one MMKV instance the app uses, opened exactly as react-native-mmkv
 * 2.12.2 opened it: root `filesDir/mmkv`, id "mmkv.default", single-process.
 *
 * Values go through MMKV's byte API, not encode(String)/decodeString():
 * react-native-mmkv wrote real UTF-8 through its C++ core, and MMKV stores a
 * string and a byte array the same way (length + raw bytes), so reading the
 * bytes and decoding them as UTF-8 gives back exactly what JS stored, emoji
 * included. (MMKV's String API converts through JNI's modified UTF-8.)
 */
object MmkvDefault {
    const val ID = "mmkv.default"

    @Volatile
    private var instance: MMKV? = null

    // Test seam (docs/e2e-testing.md): the MMKV JNI library cannot load on the
    // JVM, so e2e tests route every read/write to an in-memory store. Always
    // null in the app.
    @Volatile
    private var testBackend: KeyValueStore? = null

    internal fun useBackendForTest(backend: KeyValueStore?) {
        testBackend = backend
    }

    fun rootDirectory(context: Context): String = context.filesDir.absolutePath + "/mmkv"

    fun initialize(context: Context) {
        if (testBackend != null || instance != null) return
        synchronized(this) {
            if (instance != null) return
            MMKV.initialize(context.applicationContext, rootDirectory(context), MMKVLogLevel.LevelError)
            instance = MMKV.mmkvWithID(ID, MMKV.SINGLE_PROCESS_MODE)
        }
    }

    private fun mmkv(): MMKV = instance
        ?: error("MMKV is not initialized: MainApplication.onCreate opens it")

    fun getString(key: String): String? {
        testBackend?.let { return it.getString(key) }
        return mmkv().decodeBytes(key)?.toString(Charsets.UTF_8)
    }

    fun putString(key: String, value: String) {
        testBackend?.let { return it.putString(key, value) }
        mmkv().encode(key, value.toByteArray(Charsets.UTF_8))
    }

    fun remove(key: String) {
        testBackend?.let { return it.remove(key) }
        mmkv().removeValueForKey(key)
    }

    /** react-native-mmkv's getBoolean(): MMKV's own bool encoding. */
    fun getBoolean(key: String): Boolean? {
        testBackend?.let { return it.getBoolean(key) }
        val m = mmkv()
        return if (m.containsKey(key)) m.decodeBool(key, false) else null
    }

    fun putBoolean(key: String, value: Boolean) {
        testBackend?.let { return it.putBoolean(key, value) }
        mmkv().encode(key, value)
    }
}

/** In-memory store for JVM unit tests and previews. */
class InMemoryKeyValueStore : KeyValueStore {
    private val map = HashMap<String, String>()
    private val bools = HashMap<String, Boolean>()
    override fun getBoolean(key: String): Boolean? = synchronized(map) { bools[key] }
    override fun putBoolean(key: String, value: Boolean) = synchronized(map) { bools[key] = value }
    override fun getString(key: String): String? = synchronized(map) { map[key] }
    override fun putString(key: String, value: String) = synchronized(map) { map[key] = value }
    override fun remove(key: String) {
        synchronized(map) {
            map.remove(key)
            bools.remove(key)
        }
    }
}
