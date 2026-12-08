package com.xstreaming.stream.xcloud

import com.google.gson.JsonParser
import com.xstreaming.xcloud.XcloudIceCandidateInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class XcloudSessionApiTest {
    private val calls = ArrayList<XcloudHttpRequest>()

    /** Answers by "METHOD path-suffix"; a list answers once per call, the last one repeating. */
    private fun http(routes: Map<String, List<XcloudHttpResponse>>) = XcloudHttp { request ->
        calls.add(request)
        val path = "/" + request.url.substringAfter("/v5/sessions/")
        val key = routes.keys.firstOrNull { k ->
            val (method, suffix) = k.split(' ', limit = 2)
            method == request.method && path.endsWith(suffix)
        } ?: error("unexpected ${request.method} ${request.url}")
        val list = routes.getValue(key)
        val seen = calls.count { c ->
            c.method == request.method && c.url == request.url
        } - 1
        list[minOf(seen, list.size - 1)]
    }

    private fun ok(body: String) = XcloudHttpResponse(200, body)

    private class Tokens : XcloudGsTokenSource {
        var refreshed = 0
        override suspend fun token() = "gs1"
        override suspend fun refresh(): String { refreshed++; return "gs2" }
    }

    private fun api(http: XcloudHttp, tokens: XcloudGsTokenSource = Tokens(), kind: XcloudKind = XcloudKind.CLOUD) =
        XcloudSessionApi(
            http = http,
            host = "https://region.gssv-play-prod.xboxlive.com",
            kind = kind,
            tokens = tokens,
            transferToken = { "lpt" },
            options = XcloudSessionOptions(resolution = 1080, pollIntervalMs = 0, answerTimeoutMs = 0),
        )

    @Test
    fun startSessionPollsStateAndAnswersReadyToConnect() = runBlocking {
        val states = ArrayList<String>()
        val api = api(
            http(
                mapOf(
                    "POST /cloud/play" to listOf(ok("""{"sessionPath":"v5/sessions/cloud/SID"}""")),
                    "GET /SID/state" to listOf(
                        ok("""{"state":"WaitingForResources"}"""),
                        ok("""{"state":"ReadyToConnect"}"""),
                        ok("""{"state":"Provisioned"}"""),
                    ),
                    "POST /SID/connect" to listOf(ok("")),
                    "GET /SID/configuration" to listOf(ok("""{"keepAlivePulseInSeconds":3}""")),
                ),
            ),
        )
        api.startSession("TITLE") { states.add(it) }
        assertEquals("SID", api.sessionId)
        assertEquals(listOf("WaitingForResources", "ReadyToConnect", "Provisioned"), states)
        assertEquals(5_000L, api.keepaliveIntervalMs())

        val play = calls.first()
        val body = JsonParser.parseString(play.body).asJsonObject
        assertEquals("TITLE", body.get("titleId").asString)
        assertEquals("windows", body.getAsJsonObject("settings").get("osName").asString)
        assertEquals("Bearer gs1", play.headers["Authorization"])
        val connect = calls.first { it.url.endsWith("/connect") }
        assertEquals("lpt", JsonParser.parseString(connect.body).asJsonObject.get("userToken").asString)
    }

    @Test
    fun homeSessionsSendTheServerId() = runBlocking {
        val api = api(
            http(
                mapOf(
                    "POST /home/play" to listOf(ok("""{"sessionPath":"v5/sessions/home/SID"}""")),
                    "GET /SID/state" to listOf(ok("""{"state":"Provisioned"}""")),
                    "GET /SID/configuration" to listOf(ok("{}")),
                ),
            ),
            kind = XcloudKind.HOME,
        )
        api.startSession("CONSOLE")
        val body = JsonParser.parseString(calls.first().body).asJsonObject
        assertEquals("CONSOLE", body.get("serverId").asString)
        assertEquals("", body.get("titleId").asString)
        assertEquals(20_000L, api.keepaliveIntervalMs())
    }

    @Test
    fun failedStateIsNotRetryable() = runBlocking {
        val api = api(
            http(
                mapOf(
                    "POST /cloud/play" to listOf(ok("""{"sessionPath":"v5/sessions/cloud/SID"}""")),
                    "GET /SID/state" to listOf(
                        ok("""{"state":"Failed","errorDetails":{"code":"NoAvailableConsole","message":"busy"}}"""),
                    ),
                ),
            ),
        )
        try {
            api.startSession("TITLE")
            fail()
        } catch (e: XcloudSessionException) {
            assertEquals("Streaming failed: NoAvailableConsole busy", e.message)
            assertEquals(false, e.retryable)
        }
    }

    @Test
    fun retriesOnceWithAFreshTokenAfter401() = runBlocking {
        val tokens = Tokens()
        val api = api(
            http(mapOf("GET /cloud/active" to listOf(XcloudHttpResponse(401, ""), ok("""[{"id":1}]""")))),
            tokens,
        )
        assertEquals(1, api.activeSessions().size())
        assertEquals(1, tokens.refreshed)
        assertEquals("Bearer gs2", calls.last().headers["Authorization"])
    }

    @Test
    fun sdpAndIceExchange() = runBlocking {
        val api = api(
            http(
                mapOf(
                    "POST /cloud/play" to listOf(ok("""{"sessionPath":"v5/sessions/cloud/SID"}""")),
                    "GET /SID/state" to listOf(ok("""{"state":"Provisioned"}""")),
                    "GET /SID/configuration" to listOf(ok("{}")),
                    "POST /SID/sdp" to listOf(ok("")),
                    "GET /SID/sdp" to listOf(ok("""{"exchangeResponse":"{\"sdp\":\"v=answer\"}"}""")),
                    "POST /SID/ice" to listOf(ok("")),
                    "GET /SID/ice" to listOf(
                        ok("""{"exchangeResponse":"[{\"candidate\":\"a=candidate:1 1 UDP 1 198.51.100.1 1000 typ host \"}]"}"""),
                    ),
                ),
            ),
        )
        api.startSession("TITLE")
        assertEquals("v=answer", api.sendSdpOffer("v=offer"))
        val offer = JsonParser.parseString(calls.first { it.method == "POST" && it.url.endsWith("/sdp") }.body).asJsonObject
        assertEquals("offer", offer.get("messageType").asString)
        assertTrue(offer.getAsJsonObject("configuration").has("chatConfiguration"))

        val remote = api.sendIceCandidates(listOf(XcloudIceCandidateInfo("a=candidate:x", "0", 0)))
        assertEquals("a=candidate:1 1 UDP 2130706431 198.51.100.1 1000 typ host ", remote.first().candidate)
        assertEquals(XcloudIce.END_OF_CANDIDATES, remote.last().candidate)
        val ice = JsonParser.parseString(calls.first { it.method == "POST" && it.url.endsWith("/ice") }.body).asJsonObject
        assertEquals("a=candidate:x", ice.getAsJsonArray("candidate")[0].asJsonObject.get("candidate").asString)
    }

    @Test
    fun answerPollGivesUpAfterTheTimeout() = runBlocking {
        val api = api(
            http(
                mapOf(
                    "POST /cloud/play" to listOf(ok("""{"sessionPath":"v5/sessions/cloud/SID"}""")),
                    "GET /SID/state" to listOf(ok("""{"state":"Provisioned"}""")),
                    "GET /SID/configuration" to listOf(ok("{}")),
                    "POST /SID/sdp" to listOf(ok("")),
                    "GET /SID/sdp" to listOf(ok("")),
                ),
            ),
        )
        api.startSession("TITLE")
        try {
            api.sendSdpOffer("v=offer")
            fail()
        } catch (e: XcloudSessionException) {
            assertEquals("sdp: no answer from the service", e.message)
        }
    }

    @Test
    fun transferTokenUsesTheStoredGrant() = runBlocking {
        val requests = ArrayList<XcloudHttpRequest>()
        val http = XcloudHttp { requests.add(it); ok("""{"access_token":"lpt-token"}""") }
        val msal = XcloudTransferToken(http, { XboxRefreshGrant(msal = true, refreshToken = "rt") }, { "1.2.3.4" })
        assertEquals("lpt-token", msal.fetch())
        assertTrue(requests[0].body!!.contains("client_id=${XcloudTransferToken.MSAL_CLIENT_ID}"))
        assertTrue(requests[0].body!!.contains("refresh_token=rt"))
        assertEquals("1.2.3.4", requests[0].headers["X-Forwarded-For"])

        val xal = XcloudTransferToken(http, { XboxRefreshGrant(msal = false, refreshToken = "rt") })
        xal.fetch()
        assertTrue(requests[1].body!!.contains("client_id=${XcloudTransferToken.XAL_APP_ID}"))

        // The XAL client's response carries the token as "lpt", not access_token.
        val lptHttp = XcloudHttp { ok("""{"token_type":"bearer","lpt":"xal-lpt","refresh_token":"rt2"}""") }
        val xalLpt = XcloudTransferToken(lptHttp, { XboxRefreshGrant(msal = false, refreshToken = "rt") })
        assertEquals("xal-lpt", xalLpt.fetch())

        val signedOut = XcloudTransferToken(http, { null })
        try {
            signedOut.fetch()
            fail()
        } catch (e: XcloudSessionException) {
            assertEquals(false, e.retryable)
        }
    }

    @Test
    fun queueInfoReadsPositionAndWaitTimes() {
        val info = XcloudQueueInfo.parse(
            JsonParser.parseString("""{"state":"WaitingForResources","queuePosition":7,"waitTimes":{"estimatedTotalWaitTimeInSeconds":240}}""").asJsonObject,
        )
        assertEquals(XcloudQueueInfo(7, 240), info)
    }

    @Test
    fun queueInfoSumsAllocationAndProvisioningWhenNoTotal() {
        val info = XcloudQueueInfo.parse(
            JsonParser.parseString("""{"state":"WaitingForResources","waitTimes":{"estimatedAllocationTimeInSeconds":60,"estimatedProvisioningTimeInSeconds":30}}""").asJsonObject,
        )
        assertEquals(XcloudQueueInfo(null, 90), info)
    }

    @Test
    fun queueInfoIsEmptyWithoutFields() {
        val info = XcloudQueueInfo.parse(JsonParser.parseString("""{"state":"WaitingForResources"}""").asJsonObject)
        assertEquals(XcloudQueueInfo(null, null), info)
    }

    @Test
    fun startSessionReportsQueueInfo() = runBlocking {
        val queues = ArrayList<XcloudQueueInfo>()
        val api = api(
            http(
                mapOf(
                    "POST /cloud/play" to listOf(ok("""{"sessionPath":"v5/sessions/cloud/SID"}""")),
                    "GET /SID/state" to listOf(
                        ok("""{"state":"WaitingForResources","queuePosition":3,"estimatedTotalWaitTimeInSeconds":120}"""),
                        ok("""{"state":"Provisioned"}"""),
                    ),
                    "GET /SID/configuration" to listOf(ok("{}")),
                ),
            ),
        )
        api.startSession("TITLE", onQueue = { queues.add(it) })
        assertEquals(listOf(XcloudQueueInfo(3, 120)), queues)
    }

    @Test
    fun resumeSkipsPlayAndReadsActiveObjects() = runBlocking {
        val api = api(
            http(
                mapOf(
                    "GET /cloud/active" to listOf(
                        ok("""{"results":[{"sessionId":"SID","titleId":"T","state":"Provisioned"}]}"""),
                    ),
                    "GET /SID/state" to listOf(ok("""{"state":"Provisioned"}""")),
                    "GET /SID/configuration" to listOf(ok("{}")),
                ),
            ),
        )
        val active = XcloudActiveSessions.parse(api.activeSessions())
        val plan = XcloudActiveSessions.plan(active, XcloudKind.CLOUD, "t")
        assertTrue(plan is XcloudSessionPlan.Resume)
        api.resumeSession("SID")
        assertEquals("SID", api.sessionId)
        assertTrue(calls.none { it.method == "POST" })
    }

    @Test
    fun plansStopOtherTitlesAndIgnoreGoneSessions() {
        val a = XcloudActiveSession("A", "T1", "", "Provisioned")
        val b = XcloudActiveSession("B", "T2", "", "Provisioned")
        val gone = XcloudActiveSession("C", "T1", "", "Failed")
        assertEquals(
            XcloudSessionPlan.Resume(a, listOf(b)),
            XcloudActiveSessions.plan(listOf(a, b, gone), XcloudKind.CLOUD, "T1"),
        )
        assertEquals(
            XcloudSessionPlan.StopThenCreate(listOf(a, b)),
            XcloudActiveSessions.plan(listOf(a, b), XcloudKind.CLOUD, "T3"),
        )
        assertEquals(XcloudSessionPlan.Create, XcloudActiveSessions.plan(listOf(gone), XcloudKind.CLOUD, "T1"))
    }
}
