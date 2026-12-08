package com.xstreaming.stream.xcloud

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.xcloud.XcloudIceCandidateInfo
import kotlinx.coroutines.delay
import java.io.IOException

/** xCloud (cloud gaming) or xHome (console streaming): the `{type}` path segment. */
enum class XcloudKind(val path: String) { CLOUD("cloud"), HOME("home") }

/** One HTTP exchange; [XcloudHttp] keeps the session API testable without OkHttp. */
data class XcloudHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

data class XcloudHttpResponse(val code: Int, val body: String)

fun interface XcloudHttp {
    suspend fun execute(request: XcloudHttpRequest): XcloudHttpResponse
}

/** A non-2xx answer from the session API. */
class XcloudHttpException(val step: String, val code: Int, val body: String) :
    IOException("$step: HTTP $code")

/** The session could not start or stopped with a reason the service gave. */
class XcloudSessionException(message: String, val retryable: Boolean = true) : Exception(message)

/** The `gsToken` the session API authorizes with, and a way to get a new one after a 401/403. */
interface XcloudGsTokenSource {
    suspend fun token(): String

    /** Forget the current token and return a fresh one; null when signed out. */
    suspend fun refresh(): String?
}

/** Values shared/lib/settings.ts gives xcloudSessionClient.ts. */
data class XcloudSessionOptions(
    /** settings.resolution: 720 / 1080 / 1081 (1080p HQ); picks the osName the service sees. */
    val resolution: Int = 720,
    val locale: String = "en-US",
    /** settings.ipv6: put IPv6 remote candidates first. */
    val preferIpv6: Boolean = false,
    val pollIntervalMs: Long = 1000,
    /** Stop polling an SDP/ICE answer after this long; the TS client polled forever. */
    val answerTimeoutMs: Long = 60_000,
)

/**
 * Kotlin port of features/xcloud-session/api/xcloudSessionClient.ts: the
 * REST side of an xCloud / xHome session (`/v5/sessions/{type}/...`).
 *
 * Same requests, headers and bodies as the TS client, so the service sees
 * the same "browser" client. Differences, all on the safe side:
 * - Polls (state, SDP, ICE) are coroutines; they stop when the caller is
 *   cancelled or [markStopped] is called, and the SDP/ICE polls give up
 *   after [XcloudSessionOptions.answerTimeoutMs] instead of polling forever.
 * - Every non-2xx answer surfaces as an error. The TS client's SDP post
 *   ignored its own failure and left the promise pending.
 */
class XcloudSessionApi(
    private val http: XcloudHttp,
    private val host: String,
    private val kind: XcloudKind,
    private val tokens: XcloudGsTokenSource,
    /** The MSAL transfer token ("lpt") the service asks for in ReadyToConnect. */
    private val transferToken: suspend () -> String,
    private val options: XcloudSessionOptions = XcloudSessionOptions(),
) {
    @Volatile
    var sessionId: String = ""
        private set

    @Volatile
    private var stopped = false

    @Volatile
    private var keepAlivePulseSeconds = 20.0

    private val base get() = "$host/v5/sessions/${kind.path}"

    /** getKeepaliveIntervalMs(): the configuration's pulse, at least 5 s, 20 s by default. */
    fun keepaliveIntervalMs(): Long {
        val pulse = keepAlivePulseSeconds
        if (!pulse.isFinite() || pulse <= 0) return 20_000
        return (maxOf(pulse, 5.0) * 1000).toLong()
    }

    /** Stops state/SDP/ICE polling; [stop] calls it too. */
    fun markStopped() {
        stopped = true
    }

    /**
     * startSession(): `POST /play`, poll `/state` until Provisioned (answering
     * ReadyToConnect with `/connect`), then `GET /configuration`.
     *
     * [targetId] is the titleId for xCloud and the console's serverId for xHome.
     */
    suspend fun startSession(
        targetId: String,
        onQueue: (XcloudQueueInfo) -> Unit = {},
        onState: (String) -> Unit = {},
    ): JsonObject {
        stopped = false
        val osName = osNameFor(options.resolution)
        val play = request(
            "startSession",
            "POST",
            "$base/play",
            body = playBody(targetId, osName).toString(),
            headers = mapOf(
                "Content-Type" to "application/json",
                "X-MS-Device-Info" to deviceInfo(osName).toString(),
            ),
        )
        val sessionPath = play.asObjectOrNull()?.string("sessionPath")
            ?: throw XcloudSessionException("startSession: no sessionPath")
        sessionId = sessionPath.split('/').getOrNull(3)
            ?: throw XcloudSessionException("startSession: bad sessionPath $sessionPath")

        waitState(onState, onQueue)

        val config = loadConfiguration()
        return config
    }

    /**
     * Reconnects to a session the service already runs: no `/play`, just the
     * state poll (answering ReadyToConnect) and `/configuration`. The caller
     * then offers a new SDP as for a fresh session.
     */
    suspend fun resumeSession(
        existingId: String,
        onState: (String) -> Unit = {},
        onQueue: (XcloudQueueInfo) -> Unit = {},
    ): JsonObject {
        stopped = false
        sessionId = existingId
        waitState(onState, onQueue)
        return loadConfiguration()
    }

    /** DELETE another session of the account. */
    suspend fun stopById(id: String) {
        request("stop", "DELETE", "$base/$id", headers = JSON_HEADERS)
    }

    private suspend fun loadConfiguration(): JsonObject {
        val config = request("configuration", "GET", "$base/$sessionId/configuration", headers = JSON_HEADERS)
            .asObjectOrNull() ?: JsonObject()
        config.get("keepAlivePulseInSeconds")?.let { value ->
            val pulse = runCatching { value.asDouble }.getOrNull()
            if (pulse != null && pulse.isFinite() && pulse > 0) keepAlivePulseSeconds = pulse
        }
        return config
    }

    private suspend fun waitState(onState: (String) -> Unit, onQueue: (XcloudQueueInfo) -> Unit) {
        while (true) {
            val state = request("waitState", "GET", "$base/$sessionId/state", headers = JSON_HEADERS)
                .asObjectOrNull() ?: JsonObject()
            val name = state.string("state").orEmpty()
            if (name == "WaitingForResources") onQueue(XcloudQueueInfo.parse(state))
            onState(name)
            when (name) {
                "Provisioned" -> return
                "WaitingForResources", "Provisioning" -> {
                    if (stopped) throw XcloudCancelled()
                    delay(options.pollIntervalMs)
                }
                "ReadyToConnect" -> sendMsalAuth(transferToken())
                "Failed" -> {
                    val details = state.get("errorDetails")?.asObjectOrNull()
                    val reason = listOfNotNull(details?.string("code"), details?.string("message"))
                        .filter { it.isNotEmpty() }
                        .joinToString(" ")
                    throw XcloudSessionException(
                        "Streaming failed: " + reason.ifEmpty { "unknown" },
                        retryable = false,
                    )
                }
                else -> throw XcloudSessionException("Streaming failed (state: ${name.ifEmpty { "undefined" }})")
            }
        }
    }

    /** sendMSALAuth(): `POST /connect` with the transfer token. */
    suspend fun sendMsalAuth(userToken: String) {
        val body = JsonObject().apply { addProperty("userToken", userToken) }
        request("connect", "POST", "$base/$sessionId/connect", body = body.toString(), headers = JSON_HEADERS)
    }

    /** sendSDPOffer(): post the offer, poll `/sdp` for the answer. Returns the answer SDP. */
    suspend fun sendSdpOffer(sdp: String): String = exchangeSdp(sdp, OFFER_CONFIGURATION)

    /** sendChatSdp(): the mic renegotiation offer. Returns the answer SDP. */
    suspend fun sendChatSdp(sdp: String): String = exchangeSdp(
        sdp,
        JsonObject().apply { addProperty("isMediaStreamsChatRenegotiation", true) },
    )

    private suspend fun exchangeSdp(sdp: String, configuration: JsonObject): String {
        val body = JsonObject().apply {
            addProperty("messageType", "offer")
            addProperty("sdp", sdp)
            add("configuration", configuration)
        }
        request(
            "sdp",
            "POST",
            "$base/$sessionId/sdp",
            body = body.toString(),
            headers = mapOf("Accept" to "application/json", "Content-Type" to "application/json"),
        )
        val exchange = pollFor("sdp") { response ->
            response.asObjectOrNull()?.string("exchangeResponse")?.takeIf { it.isNotEmpty() }
        }
        val parsed = parseJson(exchange)?.asObjectOrNull()
        return parsed?.string("sdp") ?: throw XcloudSessionException("sdp: answer has no sdp")
    }

    /**
     * sendICECandidates() + checkIceResponse(): post the local candidates,
     * poll `/ice` for the remote ones, rewritten by [XcloudIce.rewriteRemoteCandidates].
     */
    suspend fun sendIceCandidates(local: List<XcloudIceCandidateInfo>): List<XcloudIceCandidateInfo> {
        val candidates = JsonArray()
        for (c in local) {
            candidates.add(
                JsonObject().apply {
                    addProperty("candidate", c.candidate)
                    addProperty("sdpMid", c.sdpMid)
                    addProperty("sdpMLineIndex", c.sdpMLineIndex)
                },
            )
        }
        val body = JsonObject().apply {
            addProperty("messageType", "iceCandidate")
            add("candidate", candidates)
        }
        request("ice", "POST", "$base/$sessionId/ice", body = body.toString(), headers = JSON_HEADERS)
        val exchange = pollFor("ice") { response ->
            response.asObjectOrNull()?.string("exchangeResponse")?.takeIf { it.isNotEmpty() }
        }
        return XcloudIce.rewriteRemoteCandidates(exchange, options.preferIpv6)
    }

    /** sendKeepalive(): `POST /keepalive {}`. */
    suspend fun sendKeepalive(): JsonElement? =
        request("keepalive", "POST", "$base/$sessionId/keepalive", body = "{}", headers = JSON_HEADERS)

    /** stopStream(): `DELETE` the session; a no-op before [startSession] got an id. */
    suspend fun stop() {
        stopped = true
        if (sessionId.isEmpty()) return
        request("stop", "DELETE", "$base/$sessionId", headers = JSON_HEADERS)
    }

    /** getActiveSessions(): empty on any failure, as in the TS client. */
    suspend fun activeSessions(): JsonArray = try {
        request("active", "GET", "$base/active", headers = JSON_HEADERS)?.let { e ->
            if (e.isJsonArray) e.asJsonArray else e.asObjectOrNull()?.sessionArrayOrNull()
        } ?: JsonArray()
    } catch (e: XcloudCancelled) {
        throw e
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        JsonArray()
    }

    private suspend fun pollFor(step: String, pick: (JsonElement?) -> String?): String {
        var waited = 0L
        while (true) {
            val response = request(step, "GET", "$base/$sessionId/$step", headers = JSON_HEADERS)
            pick(response)?.let { return it }
            if (stopped) throw XcloudCancelled()
            if (waited >= options.answerTimeoutMs) throw XcloudSessionException("$step: no answer from the service")
            delay(options.pollIntervalMs)
            waited += options.pollIntervalMs
        }
    }

    /** requestWithAuthRetry(): one retry with a fresh gsToken after a 401/403. */
    private suspend fun request(
        step: String,
        method: String,
        url: String,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): JsonElement? {
        var token = tokens.token()
        var retried = false
        while (true) {
            val response = http.execute(
                XcloudHttpRequest(method, url, headers + ("Authorization" to "Bearer $token"), body),
            )
            if (response.code in 200..299) {
                return parseJson(response.body)
            }
            if ((response.code == 401 || response.code == 403) && !retried) {
                retried = true
                token = tokens.refresh() ?: throw XcloudHttpException(step, response.code, response.body)
                continue
            }
            throw XcloudHttpException(step, response.code, response.body)
        }
    }

    private fun playBody(targetId: String, osName: String) = JsonObject().apply {
        addProperty("clientSessionId", "")
        addProperty("titleId", if (kind == XcloudKind.CLOUD) targetId else "")
        addProperty("systemUpdateGroup", "")
        add(
            "settings",
            JsonObject().apply {
                addProperty("nanoVersion", "V3;WebrtcTransport.dll")
                addProperty("enableTextToSpeech", false)
                addProperty("highContrast", 0)
                addProperty("locale", options.locale.ifEmpty { "en-US" })
                addProperty("useIceConnection", false)
                addProperty("timezoneOffsetMinutes", 120)
                addProperty("sdkType", "web")
                addProperty("osName", osName)
            },
        )
        addProperty("serverId", if (kind == XcloudKind.HOME) targetId else "")
        add("fallbackRegionNames", JsonArray())
    }

    companion object {
        private val JSON_HEADERS = mapOf("Content-Type" to "application/json")

        /** 1080 -> windows (1080p), 1081 -> tizen (1080p HQ / 1440p), else android (720p). */
        fun osNameFor(resolution: Int): String = when (resolution) {
            1080 -> "windows"
            1081 -> "tizen"
            else -> "android"
        }

        fun deviceInfo(osName: String): JsonObject = parseJson(
            """
            {"appInfo":{"env":{"clientAppId":"www.xbox.com","clientAppType":"browser",
            "clientAppVersion":"29.9.35","clientSdkVersion":"10.6.8","httpEnvironment":"prod",
            "sdkInstallId":""}},
            "dev":{"hw":{"make":"Microsoft","model":"unknown","platformType":"desktop","sdktype":"web"},
            "os":{"name":"$osName","ver":"22631.2715","platform":"desktop"},
            "displayInfo":{"dimensions":{"widthInPixels":4096,"heightInPixels":2160},
            "pixelDensity":{"dpiX":1,"dpiY":1}},
            "browser":{"browserName":"edge","browserVersion":"140.0.3485.66"}}}
            """.trimIndent(),
        )!!.asJsonObject

        private val OFFER_CONFIGURATION: JsonObject = parseJson(
            """
            {"chatConfiguration":{"bytesPerSample":2,"expectedClipDurationMs":20,
            "format":{"codec":"opus","container":"webm"},"numChannels":1,"sampleFrequencyHz":24000},
            "chat":{"minVersion":1,"maxVersion":1},
            "control":{"minVersion":1,"maxVersion":3},
            "input":{"minVersion":1,"maxVersion":8},
            "message":{"minVersion":1,"maxVersion":1}}
            """.trimIndent(),
        )!!.asJsonObject
    }
}

/** Polling stopped because the session was stopped; not an error to show. */
class XcloudCancelled : Exception("cancelled")

internal fun parseJson(text: String?): JsonElement? {
    if (text.isNullOrBlank()) return null
    return try {
        JsonParser.parseString(text)
    } catch (e: Exception) {
        null
    }
}

internal fun JsonElement?.asObjectOrNull(): JsonObject? =
    if (this != null && isJsonObject) asJsonObject else null

internal fun JsonObject.string(key: String): String? {
    val value = get(key) ?: return null
    return if (value.isJsonPrimitive) value.asString else null
}

/**
 * What the `/state` poll says about the wait while the state is WaitingForResources.
 * The service's field names are not documented, so this reads the usual spellings, at the
 * top level and under `waitTimes`; anything it does not find is null (and the UI hides it).
 */
data class XcloudQueueInfo(val position: Int?, val etaSeconds: Int?) {
    companion object {
        private val POSITION_KEYS = listOf("queuePosition", "position", "waitingPosition", "positionInQueue")
        private val ETA_KEYS = listOf("estimatedTotalWaitTimeInSeconds", "estimatedWaitTimeInSeconds", "waitTimeInSeconds")
        private val PART_KEYS = listOf("estimatedAllocationTimeInSeconds", "estimatedProvisioningTimeInSeconds")

        fun parse(state: JsonObject): XcloudQueueInfo {
            val scopes = listOfNotNull(state, state.get("waitTimes").asObjectOrNull(), state.get("waitingTimes").asObjectOrNull())
            fun number(keys: List<String>): Double? = scopes.firstNotNullOfOrNull { scope ->
                keys.firstNotNullOfOrNull { key ->
                    scope.get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }
                }
            }
            val position = number(POSITION_KEYS)?.takeIf { it.isFinite() && it >= 1 }?.toInt()
            val eta = number(ETA_KEYS) ?: run {
                // allocation + provisioning when no total is given
                val parts = PART_KEYS.mapNotNull { number(listOf(it)) }
                if (parts.isEmpty()) null else parts.sum()
            }
            return XcloudQueueInfo(position, eta?.takeIf { it.isFinite() && it > 0 }?.toInt())
        }
    }
}
