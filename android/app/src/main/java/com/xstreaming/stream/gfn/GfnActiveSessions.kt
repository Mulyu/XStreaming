package com.xstreaming.stream.gfn

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.util.TimeZone
import java.util.UUID

/**
 * A session NVIDIA already holds for the signed-in account (GET /v2/session),
 * seen when a launch starts. Reference: the OSS client Eltik/opennow
 * (cloudmatch.ts getActiveSessions / claimSession / stopSession) -- not the
 * official web bundle, so every call is traced and the launch never depends on
 * it succeeding.
 */
data class GfnActiveSession(
    val sessionId: String,
    /** CloudMatch appId of the running title ("" when the server did not say). */
    val appId: String,
    /** 1=setup/queue, 2=ready, 3=streaming. */
    val status: Int,
    /** The game server's own address; "" when only the zone load balancer is known. */
    val serverIp: String,
    /** "WxH" the session was created with, when the server reports it. */
    val resolution: String? = null,
    val fps: Int? = null,
    /** sessionControlInfo.ip: the address the official clients send the resume PUT to ("" when absent). */
    val controlIp: String = "",
    /** The session's own sdrHdrMode / appLaunchMode / enablePersistingInGameSettings, echoed on a resume. */
    val sdrHdrMode: Int? = null,
    val appLaunchMode: Int? = null,
    val persistInGameSettings: Boolean? = null,
    /**
     * The deviceHashId of the client that created or last claimed the session, when the listing
     * echoes it (null when it does not: then ownership is unknown, see [GfnTakeover]).
     */
    val ownerDeviceId: String? = null,
)

/** What a launch does about the sessions that already exist. */
sealed interface GfnSessionPlan {
    /** Same title is already running: claim it, after closing [stopFirst]. */
    data class Resume(val target: GfnActiveSession, val stopFirst: List<GfnActiveSession>) : GfnSessionPlan

    /** Other titles (or an unclaimable copy) hold seats: close them, then create. */
    data class StopThenCreate(val stop: List<GfnActiveSession>) : GfnSessionPlan

    object Create : GfnSessionPlan
}

object GfnSessionPlanner {
    fun plan(active: List<GfnActiveSession>, appId: String): GfnSessionPlan {
        if (active.isEmpty()) return GfnSessionPlan.Create
        val wanted = GfnActiveSessions.normalizeAppId(appId)
        val same = active.filter { wanted.isNotEmpty() && it.appId == wanted }
        // A streaming session beats a merely ready one; it needs the real server
        // address, the zone load balancer answers the claim PUT with HTTP 400.
        val target = same.filter { it.serverIp.isNotEmpty() }
            .sortedByDescending { it.status }
            .firstOrNull()
        if (target == null) return GfnSessionPlan.StopThenCreate(active)
        return GfnSessionPlan.Resume(target, active.filter { it.sessionId != target.sessionId })
    }
}

object GfnActiveSessions {
    /** CloudMatch error codes meaning "this account/device already has the maximum sessions". */
    val SESSION_LIMIT_CODES: Set<Long> = setOf(3237093643L, 3237093682L, 3237093715L)

    private const val ERROR_CODE_BASE = 3237093632L

    fun isSessionLimit(code: Long?): Boolean = code != null && code in SESSION_LIMIT_CODES

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.str(key: String): String? {
        val e = get(key) ?: return null
        return if (e.isJsonPrimitive) e.asString else null
    }

    private fun JsonObject.int(key: String): Int? {
        val e = get(key) ?: return null
        if (!e.isJsonPrimitive) return null
        val p = e.asJsonPrimitive
        return when {
            p.isNumber -> p.asDouble.takeIf { it.isFinite() }?.toInt()
            p.isString -> p.asString.toIntOrNull()
            else -> null
        }
    }

    /** "00123" / 123 / "123 " -> "123"; non-numeric ids are kept trimmed. */
    fun normalizeAppId(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return ""
        return s.toLongOrNull()?.toString() ?: s
    }

    private fun hostOf(url: String): String? {
        for (prefix in listOf("rtsps://", "rtsp://", "wss://", "https://")) {
            if (url.startsWith(prefix)) {
                val host = url.substring(prefix.length).substringBefore(':').substringBefore('/')
                return host.takeIf { it.isNotEmpty() && !it.startsWith(".") }
            }
        }
        return null
    }

    private fun firstIp(e: JsonElement?): String? = when {
        e == null || e.isJsonNull -> null
        e.isJsonArray -> e.asJsonArray.firstNotNullOfOrNull { if (it.isJsonPrimitive) it.asString.takeIf { s -> s.isNotEmpty() } else null }
        e.isJsonPrimitive -> e.asString.takeIf { it.isNotEmpty() }
        else -> null
    }

    private fun serverIpOf(session: JsonObject): String {
        val sig = session.arr("connectionInfo")
            ?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
            ?.firstOrNull { it.int("usage") == 14 && (firstIp(it.get("ip")) != null || it.str("resourcePath")?.let(::hostOf) != null) }
        return sig?.let { firstIp(it.get("ip")) ?: it.str("resourcePath")?.let(::hostOf) } ?: ""
    }

    private fun monitorOf(session: JsonObject): JsonObject? {
        val direct = session.arr("monitorSettings")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
        if (direct != null) return direct
        return session.obj("sessionRequestData")?.arr("clientRequestMonitorSettings")
            ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
    }

    /**
     * GET /v2/session body -> the sessions worth acting on. A body that is not a
     * statusCode-1 object yields an empty list (a listing failure must never block a launch).
     */
    fun parse(payload: JsonObject, includeSetup: Boolean = false): List<GfnActiveSession> {
        if (payload.obj("requestStatus")?.int("statusCode") != 1) return emptyList()
        val sessions = payload.arr("sessions") ?: return emptyList()
        return sessions.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val s = el.asJsonObject
            val id = s.str("sessionId")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val status = s.int("status") ?: return@mapNotNull null
            val live = status == 2 || status == 3
            if (!live && !(includeSetup && status == 1)) return@mapNotNull null
            val monitor = monitorOf(s)
            val w = monitor?.int("widthInPixels")?.takeIf { it > 0 }
            val h = monitor?.int("heightInPixels")?.takeIf { it > 0 }
            GfnActiveSession(
                sessionId = id,
                appId = normalizeAppId(s.obj("sessionRequestData")?.str("appId")),
                status = status,
                serverIp = serverIpOf(s),
                resolution = if (w != null && h != null) "${w}x$h" else null,
                fps = monitor?.int("framesPerSecond")?.takeIf { it > 0 },
                controlIp = s.obj("sessionControlInfo")?.let { firstIp(it.get("ip")) }.orEmpty(),
                sdrHdrMode = s.int("sdrHdrMode") ?: monitor?.int("sdrHdrMode"),
                appLaunchMode = s.obj("sessionRequestData")?.int("appLaunchMode"),
                persistInGameSettings = s.obj("sessionRequestData")?.get("enablePersistingInGameSettings")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean,
                ownerDeviceId = ownerOf(s),
            )
        }
    }

    /**
     * The device that owns the session, from the places the claim/create body's deviceHashId may
     * be echoed (sessionRequestData first). Null when the listing does not say.
     */
    fun ownerOf(session: JsonObject): String? =
        session.obj("sessionRequestData")?.str("deviceHashId")?.trim()?.takeIf { it.isNotEmpty() }
            ?: session.str("deviceHashId")?.trim()?.takeIf { it.isNotEmpty() }

    /** Key names (no values) of one session object of a listing, for the app log. */
    fun describeSessionKeys(session: JsonObject): String =
        session.keySet().joinToString(",") + " / " + (session.obj("sessionRequestData")?.keySet()?.joinToString(",") ?: "-")

    /** The top-level and sessionRequestData key names of a request body, for the app log (no values). */
    fun describeBodyKeys(body: JsonObject): String =
        body.keySet().joinToString(",") + " / " + (body.obj("sessionRequestData")?.keySet()?.joinToString(",") ?: "-")

    /** A short, secret-free line for the app log: count, statuses, appIds. */
    fun describe(list: List<GfnActiveSession>): String =
        if (list.isEmpty()) "none" else list.joinToString(", ") { "${it.sessionId.take(8)}:app=${it.appId.ifEmpty { "?" }}/st=${it.status}/ip=${if (it.serverIp.isEmpty()) "-" else "y"}" }

    fun describe(plan: GfnSessionPlan): String = when (plan) {
        is GfnSessionPlan.Resume -> "resume ${plan.target.sessionId.take(8)} stopFirst=${plan.stopFirst.size}"
        is GfnSessionPlan.StopThenCreate -> "stop ${plan.stop.size} then create"
        GfnSessionPlan.Create -> "create"
    }

    /**
     * PUT body that resumes a running session, the shape OpenNOW's native client sends: only the
     * identity/session fields of a create body (no monitor settings, codec, fps or bitrate: the
     * session keeps what it was created with), plus what the running session itself reports
     * ([session]'s sdrHdrMode, appLaunchMode, enablePersistingInGameSettings). The envelope's
     * top-level metaData / adUpdates are null.
     */
    fun buildClaimRequestBody(
        appId: String,
        deviceHashId: String,
        subSessionId: String = UUID.randomUUID().toString(),
        timezoneOffsetMs: Long = TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong(),
        session: GfnActiveSession? = null,
    ): JsonObject {
        fun meta(key: String, value: String) = JsonObject().apply {
            addProperty("key", key)
            addProperty("value", value)
        }
        val data = JsonObject().apply {
            val numeric = appId.toLongOrNull()
            if (numeric != null) addProperty("appId", numeric) else addProperty("appId", appId)
            addProperty("audioMode", 2)
            addProperty("remoteControllersBitmap", 0)
            addProperty("sdrHdrMode", session?.sdrHdrMode ?: 0)
            add("networkTestSessionId", null)
            add("availableSupportedControllers", JsonArray())
            addProperty("preferredController", 2)
            addProperty("clientVersion", "30.0")
            addProperty("deviceHashId", deviceHashId)
            add("internalTitle", null)
            addProperty("clientPlatformName", "windows")
            addProperty("surroundAudioInfo", 0)
            addProperty("clientTimezoneOffset", timezoneOffsetMs)
            addProperty("clientIdentification", "GFN-PC")
            add("parentSessionId", null)
            addProperty("streamerVersion", 1)
            addProperty("secureRTSPSupported", true)
            addProperty("sdkVersion", "1.0")
            addProperty("enhancedStreamMode", 1)
            session?.appLaunchMode?.let { addProperty("appLaunchMode", it) }
            session?.persistInGameSettings?.let { addProperty("enablePersistingInGameSettings", it) }
            add(
                "metaData",
                JsonArray().apply {
                    add(meta("wssignaling", "1"))
                    add(meta("SubSessionId", subSessionId))
                    add(meta("GSStreamerType", "WebRTC"))
                    add(meta("networkType", "Unknown"))
                    add(meta("ClientImeSupport", "0"))
                    add(meta("surroundAudioInfo", "2"))
                },
            )
        }
        return JsonObject().apply {
            addProperty("action", 2)
            addProperty("data", "RESUME")
            add("sessionRequestData", data)
            add("metaData", null)
            add("adUpdates", null)
        }
    }

    /**
     * NVIDIA's numeric error for a requestStatus: its unifiedErrorCode when it
     * carries one, else 3237093632 + statusCode (the web client's mapping).
     */
    fun errorCode(requestStatus: JsonObject?): Long? {
        if (requestStatus == null) return null
        val unified = requestStatus.get("unifiedErrorCode")
            ?.takeIf { it.isJsonPrimitive }?.asString?.toLongOrNull()
        if (unified != null && unified > 0) return unified
        val status = requestStatus.int("statusCode")
        return if (status != null && status > 1) ERROR_CODE_BASE + status else null
    }
}
