package com.xstreaming.settings

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * Kotlin port of entities/xbox-token/api/contentAccess.ts's
 * CONTENT_ACCESS_RELYING_PARTY + its minimal protobuf reader (the service
 * answers in protobuf; only a few fields are wanted here, so this reads just
 * the wire format rather than pulling in a library), plus features/
 * xbox-auth/api/streamingTime.ts's own summarize-and-describe-failure
 * orchestration -- for the Xbox lane's playtime row.
 */
object XboxContentAccessApi {
    const val CONTENT_ACCESS_RELYING_PARTY = "http://mp.microsoft.com/"
    private const val CONTENT_ACCESS_URL = "https://contentaccess.exp.xboxservices.com/all/v1"

    // ---- A minimal protobuf reader ---------------------------------------

    private data class Field(val no: Int, val wire: Int, val value: Long, val int32: Int, val bytes: ByteArray?)

    // Up to 10 bytes. [int32] is the low 32 bits, read the same bit-by-bit
    // way readVarint()'s own `low` accumulator in contentAccess.ts does
    // (Kotlin's Int is already 32-bit two's complement, so no `| 0` cast is
    // needed to force the width the way the JS version's lossy double does).
    private fun readVarint(buf: ByteArray, pos: Int): Triple<Long, Int, Int> {
        var value = 0L
        var scale = 1L
        var low = 0
        var next = pos
        for (i in 0 until 10) {
            if (next >= buf.size) {
                throw IllegalArgumentException("truncated varint")
            }
            val byte = buf[next++].toInt() and 0xFF
            value += (byte and 0x7f) * scale
            if (i < 5) {
                low = low or ((byte and 0x7f) shl (7 * i))
            }
            if (byte and 0x80 == 0) {
                return Triple(value, low, next)
            }
            scale *= 128
        }
        throw IllegalArgumentException("varint too long")
    }

    private fun readFields(buf: ByteArray): List<Field> {
        val fields = mutableListOf<Field>()
        var pos = 0
        while (pos < buf.size) {
            val (tagValue, _, tagNext) = readVarint(buf, pos)
            pos = tagNext
            val no = (tagValue / 8).toInt()
            val wire = (tagValue % 8).toInt()
            when (wire) {
                0 -> {
                    val (v, int32, next) = readVarint(buf, pos)
                    pos = next
                    fields.add(Field(no, wire, v, int32, null))
                }
                2 -> {
                    val (len, _, next) = readVarint(buf, pos)
                    pos = next
                    val length = len.toInt()
                    if (pos + length > buf.size) {
                        throw IllegalArgumentException("truncated field")
                    }
                    fields.add(Field(no, wire, 0, 0, buf.copyOfRange(pos, pos + length)))
                    pos += length
                }
                1 -> pos += 8
                5 -> pos += 4
                else -> throw IllegalArgumentException("unsupported wire type $wire")
            }
        }
        return fields
    }

    // ---- ContentAccessProto.StreamingGameplayData ------------------------

    enum class TimerResetFrequency { UNKNOWN, NEVER, DAILY, WEEKLY, MONTHLY }

    private val RESET_FREQUENCY = listOf(
        TimerResetFrequency.UNKNOWN,
        TimerResetFrequency.NEVER,
        TimerResetFrequency.DAILY,
        TimerResetFrequency.WEEKLY,
        TimerResetFrequency.MONTHLY,
    )

    data class StreamingGameplayTime(
        val remainingSeconds: Int = 0,
        val maxSeconds: Int = 0,
        // Epoch seconds the remaining time was last updated at (0 when not given).
        val lastUpdated: Long = 0,
        val resetFrequency: TimerResetFrequency = TimerResetFrequency.UNKNOWN,
    )

    private fun decodeGameplayTime(buf: ByteArray): StreamingGameplayTime {
        var remainingSeconds = 0
        var maxSeconds = 0
        var lastUpdated = 0L
        var resetFrequency = TimerResetFrequency.UNKNOWN
        for (f in readFields(buf)) {
            if (f.wire != 0) {
                continue
            }
            when (f.no) {
                2 -> remainingSeconds = f.int32
                3 -> lastUpdated = f.value
                4 -> maxSeconds = f.int32
                5 -> resetFrequency = RESET_FREQUENCY.getOrNull(f.value.toInt()) ?: TimerResetFrequency.UNKNOWN
            }
        }
        return StreamingGameplayTime(remainingSeconds, maxSeconds, lastUpdated, resetFrequency)
    }

    // ---- ContentAccessProto.StreamingProgramData -------------------------

    // Time that comes back on a schedule (the monthly allowance) and time
    // that does not (bought hours), both without ads; and time with ads.
    data class StreamingProgramData(
        val periodicAdFree: StreamingGameplayTime? = null,
        val persistentAdFree: StreamingGameplayTime? = null,
        val adSupported: StreamingGameplayTime? = null,
    )

    private fun decodeProgramData(buf: ByteArray): StreamingProgramData {
        var periodicAdFree: StreamingGameplayTime? = null
        var persistentAdFree: StreamingGameplayTime? = null
        var adSupported: StreamingGameplayTime? = null
        for (f in readFields(buf)) {
            val bytes = f.bytes
            if (f.wire != 2 || bytes == null) {
                continue
            }
            when (f.no) {
                2 -> periodicAdFree = decodeGameplayTime(bytes)
                3 -> persistentAdFree = decodeGameplayTime(bytes)
                4 -> adSupported = decodeGameplayTime(bytes)
            }
        }
        return StreamingProgramData(periodicAdFree, persistentAdFree, adSupported)
    }

    // ContentAccessAllV1Response field 3 is a map<puid, StreamingProgramData>:
    // the account-level streaming time. A map entry is a message of {1: key,
    // 2: value}. The first account in it is the signed-in one (the web
    // player does the same).
    internal fun decodeAccountStreamingTime(bytes: ByteArray): StreamingProgramData? {
        for (f in readFields(bytes)) {
            val mapBytes = f.bytes
            if (f.no != 3 || f.wire != 2 || mapBytes == null) {
                continue
            }
            for (entry in readFields(mapBytes)) {
                val entryBytes = entry.bytes
                if (entry.no == 2 && entry.wire == 2 && entryBytes != null) {
                    return decodeProgramData(entryBytes)
                }
            }
        }
        return null
    }

    // ---- What Settings shows ---------------------------------------------

    // Time left of one kind. The service sends -1 for "no limit".
    sealed class TimeLeft {
        object Unlimited : TimeLeft()
        data class Limited(val seconds: Int) : TimeLeft()
    }

    data class StreamingTimeSummary(
        // Time without ads: the monthly allowance plus any bought time.
        val adFree: TimeLeft,
        // Time with ads (what a game bought outside Game Pass plays with);
        // null when the account has none.
        val adSupported: TimeLeft?,
    )

    private fun timeLeft(times: List<StreamingGameplayTime>): TimeLeft {
        if (times.any { it.remainingSeconds < 0 }) {
            return TimeLeft.Unlimited
        }
        return TimeLeft.Limited(times.sumOf { it.remainingSeconds })
    }

    // null when the account carries no streaming time at all.
    internal fun summarizeStreamingTime(data: StreamingProgramData?): StreamingTimeSummary? {
        if (data == null) {
            return null
        }
        val adFree = listOfNotNull(data.periodicAdFree, data.persistentAdFree)
        if (adFree.isEmpty() && data.adSupported == null) {
            return null
        }
        return StreamingTimeSummary(
            adFree = timeLeft(adFree),
            adSupported = data.adSupported?.let { timeLeft(listOf(it)) },
        )
    }

    // Asks the service for the signed-in account's streaming time. [token]/
    // [userHash] come from an XSTS token for CONTENT_ACCESS_RELYING_PARTY.
    // null when the answer carries no account-level streaming time; a
    // failed request throws. The endpoint is reverse-engineered from the web
    // player.
    private suspend fun fetchStreamingTime(
        token: String,
        userHash: String,
        market: String,
        offering: String = "xgpuweb",
    ): StreamingProgramData? {
        val url = CONTENT_ACCESS_URL.toHttpUrl().newBuilder()
            .addQueryParameter("market", market)
            .addQueryParameter("offering", offering)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "XBL3.0 x=$userHash;$token")
            .header("Calling-App-Name", "Xbox Cloud Gaming Web")
            // Required: without a correlation vector the service answers 400.
            .header("MS-CV", "0")
            .get()
            .build()
        val (code, bytes) = GfnHttp.executeForBytes(request)
        if (code !in 200..299) {
            throw XboxAuthFailed("content access: HTTP $code")
        }
        return try {
            decodeAccountStreamingTime(bytes)
        } catch (e: Exception) {
            // The service answered, but not in the shape expected.
            throw XboxAuthFailed("decode: ${e.message ?: e}")
        }
    }

    /** Kotlin port of streamingTime.ts's StreamingTimeResult. */
    sealed class XboxStreamingTimeResult {
        // The time left; summary is null when the account carries no streaming time.
        data class Ok(val summary: StreamingTimeSummary?) : XboxStreamingTimeResult()
        // [reason] says which step failed and how (shown next to the failure).
        data class Failed(val reason: String?) : XboxStreamingTimeResult()
    }

    // Mirrors loadStreamingTime(): the signed-in account's remaining cloud
    // gaming time. Never throws. Doesn't replicate streamingTime.ts's own
    // 2-minute in-memory cache -- the Xbox lane's own LaunchedEffect
    // (SettingsScreen.kt) already only calls this once per lane visit (keyed
    // on sign-in status, not re-run on every recomposition), so there's no
    // equivalent "re-read on every focus" churn here to guard against.
    suspend fun loadXboxStreamingTime(context: Context, market: String): XboxStreamingTimeResult = withContext(Dispatchers.IO) {
        try {
            val token = XboxAuthClient.getTokenForRelyingParty(context, CONTENT_ACCESS_RELYING_PARTY)
                ?: return@withContext XboxStreamingTimeResult.Failed("no sign-in")
            val data = fetchStreamingTime(token.token, token.userHash, market)
            XboxStreamingTimeResult.Ok(summarizeStreamingTime(data))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            XboxStreamingTimeResult.Failed(e.message ?: e.toString())
        }
    }
}
