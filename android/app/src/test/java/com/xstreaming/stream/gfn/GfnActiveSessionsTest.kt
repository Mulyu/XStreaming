package com.xstreaming.stream.gfn

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GfnActiveSessionsTest {
    private fun parse(json: String) = JsonParser.parseString(json).asJsonObject

    private val listing = """
        {"requestStatus":{"statusCode":1},"sessions":[
          {"sessionId":"aaaaaaaa-1111","status":3,
           "sessionRequestData":{"appId":"100013311"},
           "monitorSettings":[{"widthInPixels":2560,"heightInPixels":1440,"framesPerSecond":120}],
           "connectionInfo":[{"usage":2,"ip":"1.1.1.1"},{"usage":14,"ip":["80.1.2.3"],"port":443,"resourcePath":"/nvst/"}],
           "sessionControlInfo":{"ip":"9.9.9.9"}},
          {"sessionId":"bbbbbbbb-2222","status":2,
           "sessionRequestData":{"appId":200000001},
           "connectionInfo":[{"usage":14,"resourcePath":"rtsps://45.6.7.8:48322"}]},
          {"sessionId":"cccccccc-3333","status":1,"sessionRequestData":{"appId":"5"}},
          {"sessionId":"dddddddd-4444","status":6,"sessionRequestData":{"appId":"6"}},
          {"status":2},
          "junk"
        ]}
    """.trimIndent()

    @Test
    fun keepsLiveSessionsAndReadsTheirFields() {
        val list = GfnActiveSessions.parse(parse(listing))
        assertEquals(listOf("aaaaaaaa-1111", "bbbbbbbb-2222"), list.map { it.sessionId })
        val first = list[0]
        assertEquals("100013311", first.appId)
        assertEquals(3, first.status)
        // The usage-14 entry's address, never the zone load balancer's.
        assertEquals("80.1.2.3", first.serverIp)
        assertEquals("2560x1440", first.resolution)
        assertEquals(120, first.fps)
        // Numeric appId and an address taken from the resourcePath host.
        assertEquals("200000001", list[1].appId)
        assertEquals("45.6.7.8", list[1].serverIp)
        assertNull(list[1].resolution)
    }

    @Test
    fun setupSessionsOnlyWhenAskedFor() {
        val ids = GfnActiveSessions.parse(parse(listing), includeSetup = true).map { it.sessionId }
        assertTrue("cccccccc-3333" in ids)
        // A session in cleanup/terminal state is never listed.
        assertFalse("dddddddd-4444" in ids)
    }

    @Test
    fun failedOrMalformedListingIsEmpty() {
        assertTrue(GfnActiveSessions.parse(parse("""{"requestStatus":{"statusCode":2},"sessions":[{"sessionId":"x","status":2}]}""")).isEmpty())
        assertTrue(GfnActiveSessions.parse(parse("""{"requestStatus":{"statusCode":1}}""")).isEmpty())
        assertTrue(GfnActiveSessions.parse(parse("{}")).isEmpty())
    }

    private fun s(id: String, app: String, status: Int = 2, ip: String = "1.2.3.4") =
        GfnActiveSession(id, app, status, ip)

    @Test
    fun noSessionsMeansCreate() {
        assertEquals(GfnSessionPlan.Create, GfnSessionPlanner.plan(emptyList(), "100"))
    }

    @Test
    fun sameTitleIsResumedAndOthersClosed() {
        val plan = GfnSessionPlanner.plan(listOf(s("a", "200"), s("b", "100", status = 2), s("c", "100", status = 3)), "100")
        plan as GfnSessionPlan.Resume
        // The streaming copy wins over the merely ready one.
        assertEquals("c", plan.target.sessionId)
        assertEquals(setOf("a", "b"), plan.stopFirst.map { it.sessionId }.toSet())
    }

    @Test
    fun appIdsCompareNumerically() {
        val plan = GfnSessionPlanner.plan(listOf(s("a", GfnActiveSessions.normalizeAppId("0100"))), "100")
        assertTrue(plan is GfnSessionPlan.Resume)
    }

    @Test
    fun otherTitleIsClosedThenCreated() {
        val plan = GfnSessionPlanner.plan(listOf(s("a", "200")), "100")
        plan as GfnSessionPlan.StopThenCreate
        assertEquals(listOf("a"), plan.stop.map { it.sessionId })
    }

    @Test
    fun sameTitleWithoutGameServerAddressCannotBeClaimed() {
        val plan = GfnSessionPlanner.plan(listOf(s("a", "100", ip = "")), "100")
        plan as GfnSessionPlan.StopThenCreate
        assertEquals(listOf("a"), plan.stop.map { it.sessionId })
    }

    @Test
    fun claimBodyResumesWithoutStreamingParameters() {
        val session = GfnActiveSession("sid", "100013311", 3, "1.2.3.4", sdrHdrMode = 0, appLaunchMode = 1, persistInGameSettings = true)
        val body = GfnActiveSessions.buildClaimRequestBody(
            "100013311", "device-1", subSessionId = "sub-1", timezoneOffsetMs = 32_400_000, session = session,
        )
        assertEquals(2, body.get("action").asInt)
        assertEquals("RESUME", body.get("data").asString)
        // The envelope's metaData / adUpdates are JSON null, not [].
        assertTrue(body.get("metaData").isJsonNull)
        assertTrue(body.get("adUpdates").isJsonNull)
        val data = body.getAsJsonObject("sessionRequestData")
        assertEquals(100013311L, data.get("appId").asLong)
        assertEquals("device-1", data.get("deviceHashId").asString)
        assertEquals(1, data.get("streamerVersion").asInt)
        assertEquals("30.0", data.get("clientVersion").asString)
        assertEquals("GFN-PC", data.get("clientIdentification").asString)
        // Echoed from the running session.
        assertEquals(1, data.get("appLaunchMode").asInt)
        assertTrue(data.get("enablePersistingInGameSettings").asBoolean)
        // fps / resolution / codec are the session's own; sending them is what the server refuses.
        for (key in listOf("requestedStreamingFeatures", "clientRequestMonitorSettings", "useOps", "accountLinked")) {
            assertFalse(key, data.has(key))
        }
        val meta = data.getAsJsonArray("metaData").map { it.asJsonObject }
        assertEquals("sub-1", meta.first { it.get("key").asString == "SubSessionId" }.get("value").asString)
        assertEquals("1", meta.first { it.get("key").asString == "wssignaling" }.get("value").asString)
        assertFalse(meta.any { it.get("key").asString == "clientPhysicalResolution" })
    }

    @Test
    fun parseReadsControlIpAndEchoedSessionFields() {
        val payload = parse(
            """{"requestStatus":{"statusCode":1},"sessions":[{"sessionId":"s1","status":3,"sdrHdrMode":0,
            "sessionControlInfo":{"ip":"5.6.7.8"},
            "connectionInfo":[{"usage":14,"ip":"1.2.3.4"}],
            "sessionRequestData":{"appId":"100013311","appLaunchMode":1,"enablePersistingInGameSettings":true}}]}""",
        )
        val s = GfnActiveSessions.parse(payload).single()
        assertEquals("5.6.7.8", s.controlIp)
        assertEquals("1.2.3.4", s.serverIp)
        assertEquals(1, s.appLaunchMode)
        assertEquals(true, s.persistInGameSettings)
    }

    @Test
    fun bodyKeysAreDescribedWithoutValues() {
        val line = GfnActiveSessions.describeBodyKeys(GfnActiveSessions.buildClaimRequestBody("1", "dev"))
        assertTrue(line.contains("action"))
        assertTrue(line.contains("deviceHashId"))
        assertFalse(line.contains("dev,") && line.contains("\"dev\""))
    }

    @Test
    fun errorCodeFromUnifiedCodeOrStatusCode() {
        assertEquals(3237093643L, GfnActiveSessions.errorCode(parse("""{"statusCode":11,"unifiedErrorCode":3237093643}""")))
        assertEquals(3237093643L, GfnActiveSessions.errorCode(parse("""{"statusCode":11}""")))
        assertEquals(3237093682L, GfnActiveSessions.errorCode(parse("""{"statusCode":50,"unifiedErrorCode":"3237093682"}""")))
        assertNull(GfnActiveSessions.errorCode(parse("""{"statusCode":1}""")))
        assertNull(GfnActiveSessions.errorCode(null))
        assertTrue(GfnActiveSessions.isSessionLimit(3237093715L))
        assertFalse(GfnActiveSessions.isSessionLimit(3237093644L))
        assertFalse(GfnActiveSessions.isSessionLimit(null))
    }

    @Test
    fun cloudMatchErrorsCarryTheirCode() {
        assertEquals(
            3237093643L,
            GfnCloudMatchCodec.errorCodeOf("""{"requestStatus":{"statusCode":11,"statusDescription":"SESSION_LIMIT_EXCEEDED"}}"""),
        )
        assertNull(GfnCloudMatchCodec.errorCodeOf("not json"))
        try {
            GfnCloudMatchCodec.toSession(
                JsonParser.parseString("""{"requestStatus":{"statusCode":11,"statusDescription":"x"}}""").asJsonObject,
                "https://b", "c", "d", GfnStreamSettings(),
            )
            org.junit.Assert.fail("expected an exception")
        } catch (e: GfnCloudMatchException) {
            assertEquals(3237093643L, e.errorCode)
        }
    }
}
