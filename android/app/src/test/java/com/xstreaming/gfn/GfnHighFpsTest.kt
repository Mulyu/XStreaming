package com.xstreaming.gfn

import com.xstreaming.settings.defaultSettings
import com.xstreaming.stream.gfn.GfnCloudMatchCodec
import com.xstreaming.stream.gfn.GfnSettingsMapping
import com.xstreaming.stream.gfn.GfnStreamSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 120 fps choice, end to end on the request side: CloudMatch body, nvstSdp, bitrate. */
class GfnHighFpsTest {
    private fun sdp(fps: Int) = buildNvstSdp(
        NvstParams(
            width = 2560,
            height = 1440,
            fps = fps,
            maxBitrateKbps = 45_000,
            partialReliableThresholdMs = 300,
            codec = "H264",
            credentials = IceCredentials("uf", "pw", "sha-256 AA:BB"),
        ),
    )

    @Test
    fun cloudMatchRequestAsksFor120FpsAndKeepsReflex() {
        val body = GfnCloudMatchCodec.buildSessionRequestBody(
            "100013311",
            GfnStreamSettings("2560x1440", 120, 45.0, "H264"),
            "device-1",
            subSessionId = "sub-1",
            timezoneOffsetMs = 0,
        )
        val data = body.getAsJsonObject("sessionRequestData")
        val monitor = data.getAsJsonArray("clientRequestMonitorSettings")[0].asJsonObject
        assertEquals(120, monitor.get("framesPerSecond").asInt)
        assertEquals(2560, monitor.get("widthInPixels").asInt)
        val features = data.getAsJsonObject("requestedStreamingFeatures")
        assertTrue(features.get("reflex").asBoolean)
        assertEquals(45_000, features.get("maxBitrateKbps").asInt)
    }

    @Test
    fun nvstSdpKeepsTheSixtyFpsProfileAtOrBelowSixty() {
        for (fps in listOf(30, 60)) {
            val text = sdp(fps)
            assertTrue(text.contains("a=video.maxFPS:$fps"))
            assertTrue(text.contains("a=vqos.drc.enable:1"))
            assertFalse(text.contains("a=vqos.dfc."))
        }
    }

    @Test
    fun nvstSdpUsesTheHighFrameRateProfileAboveSixty() {
        val text = sdp(120)
        assertTrue(text.contains("a=video.maxFPS:120"))
        assertTrue(text.contains("a=vqos.dfc.enable:1"))
        assertTrue(text.contains("a=vqos.dfc.minTargetFps:100"))
        assertFalse(text.contains("a=vqos.drc.enable:1"))
        // The rest of the profile is untouched.
        assertTrue(text.contains("a=vqos.dynamicStreamingMode:3"))
        assertTrue(text.contains("a=video.clientViewportWd:2560"))
    }

    @Test
    fun rateControlLinesForAnInBetweenRate() {
        assertTrue(rateControlLines(90).contains("a=vqos.dfc.minTargetFps:60"))
        assertEquals(listOf("a=vqos.drc.enable:1"), rateControlLines(60))
    }

    @Test
    fun autoBitrateGetsHeadroomAboveSixtyFpsAndCustomWins() {
        val auto60 = GfnSettingsMapping.streamSettings(defaultSettings.copy(gfnFps = 60.0, gfnBitrateMode = "auto"))
        val auto120 = GfnSettingsMapping.streamSettings(defaultSettings.copy(gfnFps = 120.0, gfnBitrateMode = "auto"))
        assertEquals(120, auto120.fps)
        assertEquals(30.0, auto60.maxBitrateMbps, 0.0)
        assertEquals(45.0, auto120.maxBitrateMbps, 0.0)
        // 45 stays inside the custom slider's 50 Mbps top.
        assertTrue(auto120.maxBitrateMbps <= 50.0)

        val custom = GfnSettingsMapping.streamSettings(
            defaultSettings.copy(gfnFps = 120.0, gfnBitrateMode = "custom", gfnBitrate = 25.0),
        )
        assertEquals(25.0, custom.maxBitrateMbps, 0.0)
    }
}
