package com.xstreaming.core.diag

import java.io.PrintWriter
import java.io.StringWriter

/**
 * Pure helpers for what goes into the app debug log. No Android classes, so
 * they run in plain unit tests.
 */
object LogSanitizer {
    /** A key that appears more than once, with how many times. */
    data class Duplicate(val key: String, val count: Int)

    /** The keys that occur more than once in [keys] (what a Lazy list rejects), in first-seen order. */
    fun duplicates(keys: List<String>): List<Duplicate> {
        val counts = LinkedHashMap<String, Int>()
        for (key in keys) counts[key] = (counts[key] ?: 0) + 1
        return counts.filterValues { it > 1 }.map { Duplicate(it.key, it.value) }
    }

    private val EMAIL = Regex("[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val BEARER = Regex("(?i)\\b(bearer\\s+|xbl3\\.0\\s+x=)[^\\s,\"']{6,}")
    private val JWT = Regex("eyJ[A-Za-z0-9_-]{8,}(\\.[A-Za-z0-9_-]+){0,2}")
    private val SECRET_PAIR = Regex(
        "(?i)\\b([A-Za-z_]{0,30}token|authorization|password|passwd|secret|gamertag|user(name)?|email)\\b\"?\\s*[=:]\\s*(\"[^\"]*\"|[^\\s,;&\"']+)",
    )
    // Cookie headers carry several pairs: everything to the end of the line.
    private val COOKIE = Regex("(?i)\\b(set-cookie|cookie)\\b\"?\\s*[=:][^\\r\\n]*")
    // The query string of a URL (tokens and ids travel there); the path stays.
    private val URL_QUERY = Regex("(https?://[^\\s?#\"')]+)\\?[^\\s\"')]*")

    /** Removes tokens, credentials, e-mail addresses and URL query strings from [text]. */
    fun redact(text: String): String = text
        .replace(URL_QUERY, "$1?<redacted>")
        .replace(BEARER) { "${it.groupValues[1]}<redacted>" }
        .replace(COOKIE) { "${it.groupValues[1]}=<redacted>" }
        .replace(JWT, "<jwt>")
        .replace(SECRET_PAIR) { "${it.groupValues[1]}=<redacted>" }
        .replace(EMAIL, "<email>")

    /** A throwable as one loggable block: class, redacted message and stack, capped at [maxChars]. */
    fun describe(t: Throwable, maxChars: Int = 6000): String {
        val writer = StringWriter()
        t.printStackTrace(PrintWriter(writer))
        val text = redact(writer.toString().trimEnd())
        return if (text.length <= maxChars) text else text.substring(0, maxChars) + "\n... (truncated)"
    }
}
