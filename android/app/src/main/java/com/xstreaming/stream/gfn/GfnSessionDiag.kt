package com.xstreaming.stream.gfn

import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * Compact, secret-free one-liner of a CloudMatch session object, for the stall
 * screen. Port of features/gfn-session/lib/sessionDiag.ts: shows what the
 * server decided (state, features, profile) without the ids, tokens and ICE
 * credentials that must not end up in a screenshot.
 */
object GfnSessionDiag {
    private val SKIP_KEYS = setOf(
        "sessionId",
        "subSessionId",
        "iceServerConfiguration",
        "connectionInfo",
        "sessionRequestData",
        "sessionControlInfo",
    )
    private val SECRET = Regex("token|credential|password|secret|auth|key|jwt|cookie", RegexOption.IGNORE_CASE)
    private const val MAX_VALUE = 40
    private const val MAX_DEPTH = 2

    private fun summarize(value: JsonElement?, depth: Int): String {
        if (value == null || value.isJsonNull) {
            return "null"
        }
        if (value.isJsonPrimitive) {
            val p = value.asJsonPrimitive
            if (p.isString) {
                val s = p.asString
                return if (s.length > MAX_VALUE) "${s.take(MAX_VALUE)}…" else s
            }
            if (p.isNumber) {
                val d = p.asDouble
                return if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) {
                    d.toLong().toString()
                } else {
                    d.toString()
                }
            }
            return p.asString
        }
        if (value.isJsonArray) {
            return "[${value.asJsonArray.size()}]"
        }
        if (depth >= MAX_DEPTH) {
            return "{…}"
        }
        val parts = value.asJsonObject.entrySet()
            .filter { !SECRET.containsMatchIn(it.key) }
            .map { "${it.key}=${summarize(it.value, depth + 1)}" }
        return "{${parts.joinToString(" ")}}"
    }

    fun describe(session: JsonObject?): String {
        if (session == null) {
            return "no session object"
        }
        return session.entrySet()
            .filter { it.key !in SKIP_KEYS && !SECRET.containsMatchIn(it.key) }
            .joinToString(" ") { "${it.key}=${summarize(it.value, 0)}" }
    }
}
