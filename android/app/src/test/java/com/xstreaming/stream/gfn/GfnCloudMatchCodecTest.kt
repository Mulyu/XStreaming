package com.xstreaming.stream.gfn

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GfnCloudMatchCodecTest {
    private fun parse(json: String) = JsonParser.parseString(json).asJsonObject

    @Test
    fun parsesResolutionWithFallback() {
        assertEquals(2560 to 1440, GfnCloudMatchCodec.parseResolution("2560x1440"))
        assertEquals(1920 to 1080, GfnCloudMatchCodec.parseResolution("bogus"))
        assertEquals(1920 to 1080, GfnCloudMatchCodec.parseResolution("0x720"))
    }

    @Test
    fun requestBodyCarriesSettingsAndKeepsNulls() {
        val body = GfnCloudMatchCodec.buildSessionRequestBody(
            "100013311",
            GfnStreamSettings("1280x720", 30, 15.0, "H265"),
            "device-1",
            subSessionId = "sub-1",
            timezoneOffsetMs = 32_400_000,
        )
        val data = body.getAsJsonObject("sessionRequestData")
        assertEquals("100013311", data.get("appId").asString)
        assertEquals("device-1", data.get("deviceHashId").asString)
        assertEquals(32_400_000L, data.get("clientTimezoneOffset").asLong)
        val monitor = data.getAsJsonArray("clientRequestMonitorSettings")[0].asJsonObject
        assertEquals(1280, monitor.get("widthInPixels").asInt)
        assertEquals(720, monitor.get("heightInPixels").asInt)
        assertEquals(30, monitor.get("framesPerSecond").asInt)
        val features = data.getAsJsonObject("requestedStreamingFeatures")
        assertEquals(15000, features.get("maxBitrateKbps").asInt)
        assertEquals(2, features.get("codec").asInt)
        assertFalse(features.get("reflex").asBoolean)
        val meta = data.getAsJsonArray("metaData").map { it.asJsonObject }
        assertEquals("sub-1", meta.first { it.get("key").asString == "SubSessionId" }.get("value").asString)
        assertEquals(
            """{"horizontalPixels":1280,"verticalPixels":720}""",
            meta.first { it.get("key").asString == "clientPhysicalResolution" }.get("value").asString,
        )
        // The RN app sent explicit nulls (JSON.stringify keeps them).
        assertTrue(body.toString().contains("\"internalTitle\":null"))
    }

    @Test
    fun parsesReadySessionWithWebRtcEndpoint() {
        val payload = parse(
            """{"requestStatus":{"statusCode":1},"session":{"sessionId":"s1","status":2,"gpuType":"L40",
            "seatSetupInfo":{"seatSetupStep":3,"queuePosition":0},
            "connectionInfo":[{"usage":14,"ip":"10.0.0.1","port":48322,"appLevelProtocol":6,"resourcePath":"rtsps://10.0.0.1:48322"},
                              {"usage":14,"ip":["80.1.2.3"],"port":443,"resourcePath":"/nvst/"}],
            "iceServerConfiguration":{"iceServers":[{"urls":"turn:t.example:3478","username":"u","credential":"c"}]},
            "sessionRequestData":{"secureRTSPSupported":false,"streamerVersion":1,"metaData":[{"key":"GSStreamerType","value":"WebRTC"}]}}}""",
        )
        val s = GfnCloudMatchCodec.toSession(payload, "https://jp-01.cloudmatchbeta.nvidiagrid.net", "cid", "did", GfnStreamSettings())
        assertEquals("s1", s.sessionId)
        assertTrue(s.isReady)
        assertEquals("wss://80.1.2.3/nvst/", s.signalingUrl)
        assertEquals("80.1.2.3", s.serverIp)
        assertEquals(0, s.queuePosition)
        assertEquals(3, s.seatSetupStep)
        assertEquals(listOf(GfnIceServer(listOf("turn:t.example:3478"), "u", "c")), s.iceServers)
        assertEquals("type=WebRTC rtsps=false sv=1 status=2 conns=14/p6,14", s.transportSummary)
        assertEquals("L40", s.gpuType)
        assertEquals("s1", s.toWebRtcSession().sessionId)
    }

    @Test
    fun fallsBackToDefaultIceServersAndControlIp() {
        val payload = parse(
            """{"requestStatus":{"statusCode":1},"session":{"sessionId":"s2","status":1,"queuePosition":42,
            "sessionControlInfo":{"ip":"9.9.9.9"}}}""",
        )
        val s = GfnCloudMatchCodec.toSession(payload, "https://x", "c", "d", GfnStreamSettings())
        assertEquals(42, s.queuePosition)
        assertEquals("9.9.9.9", s.serverIp)
        assertEquals("wss://9.9.9.9:443/nvst/", s.signalingUrl)
        assertEquals(2, s.iceServers.size)
        assertFalse(s.isReady)
        assertFalse(s.isFailed)
    }

    @Test
    fun errorStatusThrows() {
        try {
            GfnCloudMatchCodec.toSession(
                parse("""{"requestStatus":{"statusCode":4,"statusDescription":"INVALID"}}"""),
                "b",
                "c",
                "d",
                GfnStreamSettings(),
            )
            fail("expected an exception")
        } catch (e: GfnCloudMatchException) {
            assertEquals("CloudMatch error: INVALID (code 4)", e.message)
        }
    }

    @Test
    fun describesErrors() {
        assertEquals(
            "GFN error: SESSION_LIMIT — code 3237093643",
            GfnCloudMatchCodec.describeError(
                403,
                """{"requestStatus":{"statusDescription":"SESSION_LIMIT","unifiedErrorCode":3237093643,"statusCode":11}}""",
            ),
        )
        assertEquals(
            "GFN error: status 11",
            GfnCloudMatchCodec.describeError(400, """{"requestStatus":{"statusCode":11}}"""),
        )
        assertEquals("CloudMatch HTTP 502: bad gateway", GfnCloudMatchCodec.describeError(502, "bad gateway"))
    }

    @Test
    fun regionHelpers() {
        val info = parse(
            """{"metaData":[{"key":"local-region","value":"NP-TYO-01"},
            {"key":"NP-TYO-01","value":"https://np-tyo-01.cloudmatchbeta.nvidiagrid.net/"}]}""",
        )
        assertEquals("https://np-tyo-01.cloudmatchbeta.nvidiagrid.net", GfnCloudMatchCodec.regionFromServerInfo(info))
        assertNull(GfnCloudMatchCodec.regionFromServerInfo(parse("""{"metaData":[]}""")))
        assertEquals("jp-01", GfnCloudMatchCodec.regionLabel("https://jp-01.cloudmatchbeta.nvidiagrid.net"))
        assertEquals("default", GfnCloudMatchCodec.regionLabel(GfnCloudMatchCodec.DEFAULT_BASE_URL))
        assertEquals("1.2.3.4", GfnCloudMatchCodec.regionLabel("https://1.2.3.4"))
        assertEquals("", GfnCloudMatchCodec.regionLabel(null))
    }

    @Test
    fun signalingUrlFromResourcePath() {
        assertEquals("wss://h.example/nvst/", GfnCloudMatchCodec.buildSignalingUrl("1.1.1.1", "rtsps://h.example:48322"))
        assertEquals("wss://1.1.1.1:443/sig/", GfnCloudMatchCodec.buildSignalingUrl("1.1.1.1", "/sig/"))
        assertEquals("wss://w.example/x", GfnCloudMatchCodec.buildSignalingUrl("1.1.1.1", "wss://w.example/x"))
    }

    @Test
    fun numericAppIdOnly() {
        assertTrue(GfnCloudMatchCodec.isNumericAppId("123"))
        assertFalse(GfnCloudMatchCodec.isNumericAppId("12a"))
        assertFalse(GfnCloudMatchCodec.isNumericAppId(""))
    }
}
