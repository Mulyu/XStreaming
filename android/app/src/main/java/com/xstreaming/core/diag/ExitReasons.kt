package com.xstreaming.core.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** What Android remembers about how one earlier process of this app ended (an [ApplicationExitInfo]). */
data class ExitRecord(
    val timestamp: Long,
    val pid: Int,
    val processName: String,
    val reason: Int,
    val status: Int,
    val importance: Int,
    val description: String?,
    val pssKb: Long,
    val rssKb: Long,
)

/**
 * Logs how the app's earlier processes ended. The uncaught-exception handler only
 * sees Java exceptions; a native crash (libwebrtc, MediaCodec, GL), a kill by the
 * system or an ANR leaves no line at all, so the next start asks Android
 * (API 30+, ApplicationExitInfo) and writes what it knows, with the native
 * crash's tombstone text where there is one.
 */
object ExitReasons {
    private const val PREFS = "diag_exit"
    private const val KEY_LAST = "last_timestamp"
    private const val MAX_RECORDS = 10
    private const val MAX_TRACE_BYTES = 256 * 1024
    private const val MAX_TRACE_LINES = 150
    private const val MAX_TRACE_CHARS = 8_000

    // ApplicationExitInfo.REASON_*, written out so the formatting also runs in JVM tests.
    private val REASONS = mapOf(
        0 to "UNKNOWN", 1 to "EXIT_SELF", 2 to "SIGNALED", 3 to "LOW_MEMORY", 4 to "CRASH",
        5 to "CRASH_NATIVE", 6 to "ANR", 7 to "INITIALIZATION_FAILURE", 8 to "PERMISSION_CHANGE",
        9 to "EXCESSIVE_RESOURCE_USAGE", 10 to "USER_REQUESTED", 11 to "USER_STOPPED",
        12 to "DEPENDENCY_DIED", 13 to "OTHER", 14 to "FREEZER", 15 to "PACKAGE_STATE_CHANGE",
        16 to "PACKAGE_UPDATED",
    )
    private const val REASON_SIGNALED = 2
    private const val REASON_CRASH = 4
    private const val REASON_CRASH_NATIVE = 5
    private const val REASON_ANR = 6
    private const val REASON_EXIT_SELF = 1

    private val SIGNALS = mapOf(
        1 to "SIGHUP", 2 to "SIGINT", 3 to "SIGQUIT", 4 to "SIGILL", 5 to "SIGTRAP", 6 to "SIGABRT",
        7 to "SIGBUS", 8 to "SIGFPE", 9 to "SIGKILL", 10 to "SIGUSR1", 11 to "SIGSEGV",
        12 to "SIGUSR2", 13 to "SIGPIPE", 14 to "SIGALRM", 15 to "SIGTERM", 31 to "SIGSYS",
    )

    // ActivityManager.RunningAppProcessInfo.IMPORTANCE_*
    private val IMPORTANCES = mapOf(
        100 to "FOREGROUND", 125 to "FOREGROUND_SERVICE", 150 to "TOP_SLEEPING", 200 to "VISIBLE",
        230 to "PERCEPTIBLE", 270 to "CANT_SAVE_STATE", 300 to "SERVICE", 325 to "TOP_SLEEPING",
        350 to "CANT_SAVE_STATE", 400 to "CACHED", 1000 to "GONE",
    )

    fun reasonName(reason: Int): String = REASONS[reason] ?: "REASON_$reason"

    fun importanceName(importance: Int): String = IMPORTANCES[importance] ?: "importance_$importance"

    /** The status means a signal for SIGNALED and CRASH_NATIVE, an exit code for EXIT_SELF/CRASH. */
    fun statusText(reason: Int, status: Int): String = when (reason) {
        REASON_SIGNALED, REASON_CRASH_NATIVE -> "signal $status" + (SIGNALS[status]?.let { " ($it)" } ?: "")
        REASON_EXIT_SELF, REASON_CRASH -> "exit code $status"
        else -> "status $status"
    }

    /** The tombstone (native crash) or ANR trace is worth reading. */
    fun wantsTrace(reason: Int): Boolean = reason == REASON_CRASH_NATIVE || reason == REASON_ANR

    fun format(record: ExitRecord, zone: TimeZone = TimeZone.getDefault()): String {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = zone }
            .format(Date(record.timestamp))
        val description = record.description?.takeIf { it.isNotBlank() }?.let { " desc=\"$it\"" }.orEmpty()
        return "previous process ended at $time: ${reasonName(record.reason)}, " +
            "${statusText(record.reason, record.status)}, ${importanceName(record.importance)}, " +
            "pid=${record.pid} ${record.processName}, pss=${record.pssKb}KB rss=${record.rssKb}KB$description"
    }

    /** The entries newer than [lastLogged], oldest first. */
    fun <T> newerThan(items: List<T>, lastLogged: Long, timestamp: (T) -> Long): List<T> =
        items.filter { timestamp(it) > lastLogged }.sortedBy(timestamp)

    /** Runs of printable ASCII of at least [minLength] characters, like the `strings` tool. */
    fun printableStrings(bytes: ByteArray, minLength: Int = 4): List<String> {
        val result = ArrayList<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.length >= minLength) result.add(current.toString())
            current.setLength(0)
        }
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E || c == 0x09) current.append(c.toChar()) else flush()
        }
        flush()
        return result
    }

    // Frames (library paths, native symbols), the signal line and the abort message.
    private val INTEREST = Regex(
        "signal|SIG[A-Z]+|[Aa]bort|fault|backtrace|\\.so\\b|libc\\b|libart|^Java_|^_Z[N0-9]|" +
            "MediaCodec|com\\.xstreaming|org\\.webrtc|Fatal|FATAL|assert|CHECK|\\bpc \\d|#\\d\\d",
    )
    private const val HEAD_LINES = 8
    private const val HEAD_LINE_CHARS = 100
    private const val INTEREST_LINE_CHARS = 160

    /**
     * The part of a tombstone worth a log line budget: its first few lines (arch, build,
     * process) and the lines that name a signal, an abort message or a frame. Memory and
     * register dumps are not frames, so they are left out, and every line is cut short,
     * because a long run of printable bytes in a dump could be someone's token. Consecutive
     * repeats are dropped; the result is cut at [maxLines] / [maxChars].
     */
    fun summarizeTrace(strings: List<String>, maxLines: Int = MAX_TRACE_LINES, maxChars: Int = MAX_TRACE_CHARS): String {
        val deduped = ArrayList<String>()
        for (s in strings) if (deduped.lastOrNull() != s) deduped.add(s)
        val head = deduped.take(HEAD_LINES).map { it.take(HEAD_LINE_CHARS) }
        val interesting = deduped.drop(HEAD_LINES).filter { INTEREST.containsMatchIn(it) }.map { it.take(INTEREST_LINE_CHARS) }
        val out = StringBuilder()
        var lines = 0
        var truncated = false
        for (line in head + interesting) {
            if (lines >= maxLines || out.length + line.length + 1 > maxChars) {
                truncated = true
                break
            }
            out.append(line).append('\n')
            lines++
        }
        if (truncated) out.append("...(truncated)\n")
        return out.toString().trimEnd()
    }

    /** At the app's start: logs, off the main thread, how the earlier processes ended. Never throws. */
    fun reportAsync(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val app = context.applicationContext
        try {
            Thread({ runCatching { report(app) } }, "diag-exit").apply { isDaemon = true }.start()
        } catch (_: Throwable) {
            // Starting the thread failed: nothing else to do.
        }
    }

    private fun report(context: Context) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val infos = manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_RECORDS)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST, 0L)
        for (info in newerThan(infos, last) { it.timestamp }) {
            val record = toRecord(info)
            var message = format(record)
            if (wantsTrace(record.reason)) {
                val trace = readTrace(info)
                if (trace.isNotEmpty()) message += "\n$trace"
            }
            // Written before it is marked as reported: a kill in between logs it again, never loses it.
            Diagnostics.logDirect("exit", message)
            // commit(), not apply(): a process that dies again right away must not log it a third time.
            prefs.edit().putLong(KEY_LAST, record.timestamp).commit()
        }
    }

    private fun toRecord(info: ApplicationExitInfo) = ExitRecord(
        timestamp = info.timestamp,
        pid = info.pid,
        processName = info.processName,
        reason = info.reason,
        status = info.status,
        importance = info.importance,
        description = info.description,
        pssKb = info.pss,
        rssKb = info.rss,
    )

    /** The tombstone is protobuf on Android 12+ (text before): read it as strings. */
    private fun readTrace(info: ApplicationExitInfo): String = try {
        info.traceInputStream?.use { stream ->
            val bytes = ByteArray(MAX_TRACE_BYTES)
            var total = 0
            while (total < bytes.size) {
                val n = stream.read(bytes, total, bytes.size - total)
                if (n <= 0) break
                total += n
            }
            "trace: " + summarizeTrace(printableStrings(bytes.copyOf(total)))
        }.orEmpty()
    } catch (_: Throwable) {
        ""
    }
}
