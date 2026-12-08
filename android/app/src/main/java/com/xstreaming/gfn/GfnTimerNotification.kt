package com.xstreaming.gfn

import com.google.gson.JsonParser
import com.xstreaming.core.diag.LogSanitizer
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What a GeForce NOW timer warning is about. */
enum class GfnTimerKind { LIMIT, IDLE, MAX }

/**
 * A `{"timerNotification":{"code":N,"secondsLeft":S}}` message from the server's control
 * channel. The raw [code] mapping follows the OSS client OpenNOW (1 and 2: the session time
 * limit is near, 4: idle timeout, 6: the maximum session time); how long before the end the
 * server sends it is decided by the server and not documented, which is why every control
 * message is also logged (see [GfnControlMessageLog]).
 */
data class GfnTimerNotification(val code: Int, val secondsLeft: Long?) {
    /**
     * True for the SESSION_LENGTH_TIMER the server sends right after connecting: it states how
     * long the session may last, it is not a warning, so it must not raise a banner.
     */
    val isSessionLength: Boolean get() = code == SESSION_LENGTH_CODE

    /** Null for a code this client does not know. */
    val kind: GfnTimerKind?
        get() = when (code) {
            1, 2, SESSION_LENGTH_CODE -> GfnTimerKind.LIMIT
            4 -> GfnTimerKind.IDLE
            6 -> GfnTimerKind.MAX
            else -> null
        }

    companion object {
        /** A code of our own for [isSessionLength]; the server's timerNotification codes are small. */
        const val SESSION_LENGTH_CODE = 1000

        /**
         * The notification in [text], or null when it is anything else (or malformed). Never
         * throws. Two shapes exist: `{"timerNotification":{"code":N,"secondsLeft":S}}` (OpenNOW's
         * reading) and the `customMessage` / SESSION_LENGTH_TIMER the device log showed (see
         * [parseSessionLength]).
         */
        fun parse(text: String): GfnTimerNotification? {
            val trimmed = text.trim()
            if (!trimmed.startsWith("{")) return null
            return try {
                val root = JsonParser.parseString(trimmed)
                if (!root.isJsonObject) return null
                parseSessionLength(root.asJsonObject)?.let { return it }
                val node = root.asJsonObject.get("timerNotification")
                if (node == null || !node.isJsonObject) return null
                val obj = node.asJsonObject
                val code = number(obj.get("code"))?.toInt() ?: return null
                val seconds = number(obj.get("secondsLeft"))?.takeIf { it >= 0.0 && it.isFinite() }?.toLong()
                GfnTimerNotification(code, seconds)
            } catch (e: Exception) {
                null
            }
        }

        /**
         * A real device sent, a second after connecting:
         * `{"customMessage":"{\"messageType\":\"SESSION_LENGTH_TIMER\",...,\"data\":\"{...,
         * \\\"timerData\\\":{\\\"timerType\\\":\\\"DEFAULT\\\",\\\"presentDurationMS\\\":0,
         * \\\"beforeEventMS\\\":21600053}}\"}"}` on a plan whose sessions last 6 hours
         * (21600000 ms), so `beforeEventMS` is the time from now until the session ends. The
         * message nests JSON strings twice (customMessage, then data).
         */
        private fun parseSessionLength(root: com.google.gson.JsonObject): GfnTimerNotification? {
            val outer = nestedJson(root.get("customMessage")) ?: return null
            if (outer.get("messageType")?.takeIf { it.isJsonPrimitive }?.asString != "SESSION_LENGTH_TIMER") return null
            val inner = nestedJson(outer.get("data")) ?: return null
            val timer = inner.get("timerData")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val ms = number(timer.get("beforeEventMS"))?.takeIf { it >= 0.0 && it.isFinite() } ?: return null
            return GfnTimerNotification(SESSION_LENGTH_CODE, (ms / 1000.0).toLong())
        }

        /** A JSON object held in a string (or already an object), or null. */
        private fun nestedJson(element: com.google.gson.JsonElement?): com.google.gson.JsonObject? {
            if (element == null) return null
            if (element.isJsonObject) return element.asJsonObject
            if (!element.isJsonPrimitive || !element.asJsonPrimitive.isString) return null
            return try {
                JsonParser.parseString(element.asString).takeIf { it.isJsonObject }?.asJsonObject
            } catch (e: Exception) {
                null
            }
        }

        private fun number(element: com.google.gson.JsonElement?): Double? {
            if (element == null || !element.isJsonPrimitive) return null
            val primitive = element.asJsonPrimitive
            return when {
                primitive.isNumber -> primitive.asDouble
                primitive.isString -> primitive.asString.toDoubleOrNull()
                else -> null
            }
        }
    }
}

/** Decoding and logging of the messages the server sends on its own data channels. */
object GfnControlMessages {
    private const val PREVIEW_CHARS = 200

    /**
     * A message that mentions a timer is the one whose fields we still have to learn (the
     * device log showed a 700 character SESSION_LENGTH_TIMER customMessage cut off at the
     * preview), so it is logged in full, up to this many characters.
     */
    private const val TIMER_PREVIEW_CHARS = 4000
    private const val PREVIEW_BYTES = 16

    /** [bytes] as UTF-8 text, or null when they are not valid UTF-8. */
    fun decodeText(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }

    /** One redacted log line for a message: the channel, its size and the start of its content. */
    fun describe(label: String, bytes: ByteArray, text: String?): String {
        val content = if (text != null) {
            val limit = if (text.contains("timer", ignoreCase = true)) TIMER_PREVIEW_CHARS else PREVIEW_CHARS
            "text=" + LogSanitizer.redact(text.take(limit).replace('\n', ' '))
        } else {
            "hex=" + bytes.take(PREVIEW_BYTES).joinToString("") { "%02x".format(it) }
        }
        return "channel=$label len=${bytes.size} $content"
    }
}

/**
 * Decides which control-channel messages are written to the log: the first few of every
 * channel (so a real device log shows what the server sends), every message that mentions a
 * timer (the lead times are what we want to learn) and a rare sample of the rest (a stats
 * channel may be chatty).
 */
class GfnControlMessageLog(
    private val firstN: Int = FIRST_N,
    private val sampleEvery: Int = SAMPLE_EVERY,
) {
    private val counts = ConcurrentHashMap<String, AtomicInteger>()

    fun shouldLog(label: String, text: String?): Boolean {
        val n = counts.computeIfAbsent(label) { AtomicInteger(0) }.incrementAndGet()
        if (n <= firstN) return true
        if (text != null && text.contains("timer", ignoreCase = true)) return true
        return n % sampleEvery == 0
    }

    companion object {
        const val FIRST_N = 12
        const val SAMPLE_EVERY = 200
    }
}
