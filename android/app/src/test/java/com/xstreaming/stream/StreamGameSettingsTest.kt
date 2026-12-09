package com.xstreaming.stream

import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.settings.defaultSettings
import com.xstreaming.stream.gfn.GfnCodecSupport
import com.xstreaming.stream.gfn.GfnSettingsMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamGameSettingsTest {
    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    @Test
    fun aGameWithNothingStoredUsesTheAppWideSettings() {
        val store = StreamGameSettingsStore(MemoryStore())
        assertEquals(defaultSettings, store.effective(defaultSettings, "gfn:1"))
    }

    @Test
    fun theGamesOwnValuesOverlayTheDefaultsAndPersist() {
        val kv = MemoryStore()
        StreamGameSettingsStore(kv).put("gfn:1", StreamGameSettings(gfnFps = 120.0, gfnCodec = "AV1"))
        val eff = StreamGameSettingsStore(kv).effective(defaultSettings, "gfn:1")
        assertEquals(120.0, eff.gfnFps, 0.0)
        assertEquals("AV1", eff.gfnCodec)
        assertEquals(defaultSettings.gfnResolution, eff.gfnResolution)
        // Another game is untouched.
        assertEquals(defaultSettings, StreamGameSettingsStore(kv).effective(defaultSettings, "gfn:2"))
        assertTrue(kv.map.keys.all { it.startsWith("stream.settings.") })
    }

    @Test
    fun clearingRemovesTheStoredKey() {
        val kv = MemoryStore()
        val store = StreamGameSettingsStore(kv)
        store.put("xcloud:9", StreamGameSettings(resolution = 1080.0))
        store.clear("xcloud:9")
        assertTrue(kv.map.isEmpty())
    }

    @Test
    fun tappingASettingStoresOnlyThatSettingsNextValue() {
        val stored = StreamSettingRows.cycle(StreamSettingId.GFN_FPS, defaultSettings, StreamGameSettings(), listOf("H264"))
        assertEquals(120.0, stored.gfnFps!!, 0.0) // 60 -> 120
        assertEquals(null, stored.gfnCodec)
        val wrapped = StreamSettingRows.cycle(StreamSettingId.GFN_FPS, defaultSettings.copy(gfnFps = 120.0), stored, listOf("H264"))
        assertEquals(30.0, wrapped.gfnFps!!, 0.0)
    }

    @Test
    fun bitrateCyclesAutoThenCustomStepsThenAuto() {
        var s = defaultSettings
        var stored = StreamGameSettings()
        val seen = mutableListOf<String>()
        repeat(11) {
            stored = StreamSettingRows.cycle(StreamSettingId.GFN_BITRATE, s, stored, listOf("H264"))
            s = stored.applyTo(defaultSettings)
            seen += if (s.gfnBitrateMode == "custom") "${s.gfnBitrate.toInt()}" else "auto"
        }
        assertEquals(listOf("10", "20", "30", "40", "50", "75", "100", "125", "150", "auto", "10"), seen)
    }

    @Test
    fun codecRowOnlyAppearsWhenMoreThanH264IsOffered() {
        val one = StreamSettingRows.rows(true, defaultSettings, listOf("H264"), "Auto")
        assertTrue(one.none { it.id == StreamSettingId.GFN_CODEC })
        val many = StreamSettingRows.rows(true, defaultSettings, listOf("H264", "H265", "AV1"), "Auto")
        assertEquals("H.264", many.first { it.id == StreamSettingId.GFN_CODEC }.valueLabel)
        val next = StreamSettingRows.cycle(StreamSettingId.GFN_CODEC, defaultSettings, StreamGameSettings(), listOf("H264", "H265", "AV1"))
        assertEquals("H265", next.gfnCodec)
    }

    @Test
    fun xcloudRowsAreResolutionAndCodecProfile() {
        val rows = StreamSettingRows.rows(false, defaultSettings, emptyList(), "Auto")
        assertEquals(listOf(StreamSettingId.XCLOUD_RESOLUTION, StreamSettingId.XCLOUD_CODEC), rows.map { it.id })
    }

    @Test
    fun theGfnCodecSettingReachesTheSessionAndUnknownFallsBackToH264() {
        assertEquals("H265", GfnSettingsMapping.streamSettings(defaultSettings.copy(gfnCodec = "h265")).codec)
        assertEquals("H264", GfnSettingsMapping.streamSettings(defaultSettings.copy(gfnCodec = "VP9")).codec)
        assertEquals(listOf("H264"), GfnCodecSupport.offered(hevc = false, av1 = false, current = "H264"))
        assertEquals(listOf("H264", "H265", "AV1"), GfnCodecSupport.offered(hevc = true, av1 = true, current = "H264"))
        // A stored choice the device cannot decode stays listed so the row still shows it.
        assertEquals(listOf("H264", "AV1"), GfnCodecSupport.offered(hevc = false, av1 = false, current = "AV1"))
    }
}
