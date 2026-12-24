package com.xstreaming.stream

import com.xstreaming.core.data.KeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameSettingsEditorTest {
    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private val gfn = GameSettingsTarget.Gfn(listOf("111", "", "222", "111"))

    @Test
    fun keysFollowTheStreamsGameKeys() {
        assertEquals(listOf("gfn:111", "gfn:222"), GameSettingsEditor.keys(gfn))
        assertEquals(listOf("xcloud:9N"), GameSettingsEditor.keys(GameSettingsTarget.Xcloud("9N")))
        assertTrue(GameSettingsEditor.keys(GameSettingsTarget.Xcloud("")).isEmpty())
    }

    @Test
    fun gfnSettingsAreSharedByEveryStore() {
        val kv = MemoryStore()
        val store = StreamGameSettingsStore(kv)
        GameSettingsEditor.save(store, gfn, StreamGameSettings(gfnFps = 120.0))
        assertEquals(120.0, store.get("gfn:111").gfnFps!!, 0.0)
        assertEquals(120.0, store.get("gfn:222").gfnFps!!, 0.0)
        assertTrue(kv.map.keys.all { it.startsWith("stream.settings.") })
    }

    @Test
    fun loadReadsTheFirstStoreThatHasSettings() {
        val store = StreamGameSettingsStore(MemoryStore())
        store.put("gfn:222", StreamGameSettings(gfnCodec = "AV1"))
        assertEquals("AV1", GameSettingsEditor.load(store, gfn).gfnCodec)
        assertTrue(GameSettingsEditor.load(store, GameSettingsTarget.Gfn(listOf("999"))).isEmpty)
    }

    @Test
    fun savingNothingClearsEveryStore() {
        val kv = MemoryStore()
        val store = StreamGameSettingsStore(kv)
        GameSettingsEditor.save(store, gfn, StreamGameSettings(gfnFps = 30.0))
        GameSettingsEditor.save(store, gfn, StreamGameSettings())
        assertTrue(kv.map.isEmpty())
    }

    @Test
    fun overrideCountCountsOnlyWhatWasSet() {
        assertEquals(0, GameSettingsEditor.overrideCount(StreamGameSettings()))
        assertEquals(2, GameSettingsEditor.overrideCount(StreamGameSettings(gfnFps = 60.0, gfnBitrateMode = "custom", gfnBitrate = 40.0).copy(gfnBitrate = null)))
    }

    @Test
    fun anInheritedBitrateSnapsToASliderStep() {
        assertEquals(50.0, GameSettingsEditor.snapBitrate(55.0), 0.0)
        assertEquals(75.0, GameSettingsEditor.snapBitrate(80.0), 0.0)
        assertEquals(75.0, GameSettingsEditor.withBitrate(StreamGameSettings(), "custom", 76.0).gfnBitrate!!, 0.0)
    }

    @Test
    fun bitrateModes() {
        val base = StreamGameSettings(gfnBitrateMode = "custom", gfnBitrate = 40.0)
        assertNull(GameSettingsEditor.withBitrate(base, null, null).gfnBitrateMode)
        assertNull(GameSettingsEditor.withBitrate(base, "auto", null).gfnBitrate)
        assertEquals("auto", GameSettingsEditor.withBitrate(base, "auto", null).gfnBitrateMode)
        val custom = GameSettingsEditor.withBitrate(StreamGameSettings(), "custom", null)
        assertEquals("custom", custom.gfnBitrateMode)
        assertEquals(50.0, custom.gfnBitrate!!, 0.0)
    }
}
