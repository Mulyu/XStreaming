package com.xstreaming.stream.xcloud

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** A session the service already holds for the account (`GET /v5/sessions/{type}/active`). */
data class XcloudActiveSession(
    val sessionId: String,
    /** xCloud title id; "" for xHome or when the service did not say. */
    val titleId: String,
    /** xHome console id; "" for xCloud. */
    val serverId: String,
    /** Provisioned / ReadyToConnect / Provisioning / WaitingForResources / ... */
    val state: String,
)

/** What a launch does about the sessions that already exist. */
sealed interface XcloudSessionPlan {
    /** The same target is already up: reconnect to [target], after closing [stopFirst]. */
    data class Resume(val target: XcloudActiveSession, val stopFirst: List<XcloudActiveSession>) : XcloudSessionPlan

    /** Other targets (or an unusable copy) hold seats: close them, then create. */
    data class StopThenCreate(val stop: List<XcloudActiveSession>) : XcloudSessionPlan

    object Create : XcloudSessionPlan
}

object XcloudActiveSessions {
    /** States a running session can be reconnected from; the others are still being set up or going away. */
    private val RESUMABLE = setOf("Provisioned", "ReadyToConnect")

    /** Sessions already stopping or failed are the service's to clean up. */
    private val GONE = setOf("Failed", "Stopped", "Stopping", "Deleted", "Deprovisioning")

    fun parse(array: JsonArray): List<XcloudActiveSession> = array.mapNotNull { element ->
        val o = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val id = o.string("sessionId")?.takeIf { it.isNotEmpty() }
            ?: o.string("sessionPath")?.split('/')?.getOrNull(3)?.takeIf { it.isNotEmpty() }
            ?: return@mapNotNull null
        XcloudActiveSession(
            sessionId = id,
            titleId = o.string("titleId").orEmpty(),
            serverId = o.string("serverId").orEmpty(),
            state = o.string("state").orEmpty(),
        )
    }

    /** [targetId] is the titleId (xCloud) or the console serverId (xHome). */
    fun plan(active: List<XcloudActiveSession>, kind: XcloudKind, targetId: String): XcloudSessionPlan {
        val live = active.filter { it.state !in GONE }
        if (live.isEmpty()) return XcloudSessionPlan.Create
        val same = live.filter {
            targetId.isNotEmpty() && it.state in RESUMABLE &&
                (if (kind == XcloudKind.CLOUD) it.titleId else it.serverId).equals(targetId, ignoreCase = true)
        }
        val target = same.firstOrNull { it.state == "Provisioned" } ?: same.firstOrNull()
            ?: return XcloudSessionPlan.StopThenCreate(live)
        return XcloudSessionPlan.Resume(target, live.filter { it.sessionId != target.sessionId })
    }
}

internal fun JsonObject.sessionArrayOrNull(): JsonArray? =
    listOf("results", "sessions", "value").firstNotNullOfOrNull { key ->
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray
    }
