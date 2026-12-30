package com.xstreaming.core.diag

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import com.xstreaming.AppDebugLog

/**
 * Writes investigation traces into [AppDebugLog] (`filesDir/app_debug.log`),
 * the file the user can download from Settings (Others > Download logs).
 *
 * What is NOT logged: tokens, Authorization headers, user names, e-mail
 * addresses (see [LogSanitizer.redact]) and wishlist contents (counts only).
 */
object Diagnostics {
    private const val TAG = "Diagnostics"
    private const val MAX_REPEATS = 3

    @Volatile
    private var appContext: Context? = null

    private val seen = HashMap<String, Int>()

    /** Called once from MainApplication: crash handler and the startup summary. */
    fun install(app: Application) {
        appContext = app.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                // Queued lines first, so the crash is last and nothing before it is lost.
                // (bounded wait; the executor stays usable for other threads)
                try {
                    writer.submit {}.get(300, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (_: Exception) {
                    // Timed out or interrupted: write the crash line anyway (AppDebugLog is synchronized).
                }
                logNow("crash", "Uncaught exception on thread \"${thread.name}\"\n${LogSanitizer.describe(error)}")
            } catch (_: Throwable) {
                // Never let the log hide the crash.
            }
            // Show the log on a screen of its own (the TV has no way to fetch it), then let the
            // process die as before. The activity is started in another process.
            CrashReportActivity.show(app)
            try {
                Thread.sleep(500)
            } catch (_: InterruptedException) {
            }
            previous?.uncaughtException(thread, error)
        }
        try {
            log("startup", startupSummary(app))
        } catch (e: Throwable) {
            Log.w(TAG, "startup summary failed", e)
        }
        // How the earlier processes ended (a native crash leaves no line of its own).
        ExitReasons.reportAsync(app)
    }

    /** Disk writes happen off the caller's thread (it may be the UI thread mid-scroll). */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "diag-log").apply { isDaemon = true }
    }

    fun log(tag: String, message: String) {
        val context = appContext ?: return
        try {
            writer.execute { write(context, tag, message) }
        } catch (e: Throwable) {
            Log.w(TAG, "log failed", e)
        }
    }

    /**
     * One step of a stream session. Unlike [log] it writes on the calling thread, so the
     * line is on disk when this returns and survives a native crash in the step that
     * follows (a hand-off to the writer thread could be lost). Appending a line takes
     * well under a millisecond; when the log passes its 1MB cap it is trimmed, which takes
     * longer. For steps that precede native work and session milestones, not per-frame
     * or per-event lines (use [log] for those).
     */
    fun trace(tag: String, message: String) {
        val context = appContext ?: return
        write(context, tag, message)
    }

    /**
     * For a worker thread that has its own place in line (the exit-reason report): writes on
     * the calling thread, so the line is on disk when this returns and the shared [writer]
     * queue stays short for [trace].
     */
    internal fun logDirect(tag: String, message: String) {
        val context = appContext ?: return
        write(context, tag, message)
    }

    /** For the crash handler: the process is about to die, so the line must be on disk first. */
    private fun logNow(tag: String, message: String) {
        val context = appContext ?: return
        write(context, tag, message)
    }

    private fun write(context: Context, tag: String, message: String) {
        try {
            AppDebugLog.log(context, tag, LogSanitizer.redact(message))
        } catch (e: Throwable) {
            Log.w(TAG, "log failed", e)
        }
    }

    /**
     * A handled failure ([what] names the operation). At most [MAX_REPEATS]
     * per operation and exception class per process, so a retry loop or a
     * fast scroll over broken images can't flood the file.
     */
    fun logError(what: String, error: Throwable) {
        // A job cancelled by leaving the screen is not a failure.
        if (error is kotlinx.coroutines.CancellationException) return
        val signature = "$what|${error.javaClass.name}"
        val count = synchronized(seen) {
            val next = (seen[signature] ?: 0) + 1
            seen[signature] = next
            next
        }
        if (count > MAX_REPEATS) return
        val context = appContext ?: return
        // Formatting (stack, regexes, memory state) happens on the writer thread too.
        try {
            writer.execute {
                try {
                    val body = if (error is OutOfMemoryError) {
                        // Decode failures: the stack of an OOM is noise, memory state is the signal.
                        "${error.javaClass.name} ${memoryState(context)}"
                    } else {
                        LogSanitizer.describe(error)
                    }
                    write(context, "error", "$what: $body")
                } catch (_: Throwable) {
                    // Logging must never take the app down (an OOM here is likely).
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "logError failed", e)
        }
    }

    /**
     * Warns once per list build (and distinct set of duplicates) when [keys]
     * has repeats, which crashes a Lazy list with `Key "..." was already used`.
     * [includeNames] false logs counts only (for user data such as the wishlist).
     */
    fun reportDuplicateKeys(screen: String, keys: List<String>, includeNames: Boolean = true) {
        val dups = LogSanitizer.duplicates(keys)
        if (dups.isEmpty()) return
        val detail = if (includeNames) {
            dups.take(10).joinToString { "\"${LogSanitizer.redact(it.key)}\" x${it.count}" }
        } else {
            "names hidden"
        }
        val message = "duplicate list keys on $screen: ${dups.size} key(s), ${dups.sumOf { it.count - 1 }} extra item(s) of ${keys.size}; $detail"
        // One line per screen and duplicate set; a paging list adds items but not new duplicates.
        val signature = "dup|$screen|${dups.map { it.key }.toSet().hashCode()}"
        val allowed = synchronized(seen) {
            val perScreen = "dupcount|$screen"
            val n = seen[perScreen] ?: 0
            if (seen.containsKey(signature) || n >= MAX_REPEATS) {
                false
            } else {
                seen[signature] = 1
                seen[perScreen] = n + 1
                true
            }
        }
        if (allowed) log("warn", message)
    }

    /** App version, device, OS, ABIs and memory, once per launch. */
    private fun startupSummary(app: Application): String {
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        @Suppress("DEPRECATION")
        val code = info.versionCode
        return "app ${info.versionName} ($code), ${Build.MANUFACTURER} ${Build.MODEL}, " +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
            "abis=${Build.SUPPORTED_ABIS.joinToString("/")}, ${memoryState(app)}"
    }

    private fun memoryState(context: Context? = appContext): String {
        val runtime = Runtime.getRuntime()
        val maxHeapMb = runtime.maxMemory() / MB
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / MB
        val manager = context?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val classes = manager?.let { "memoryClass=${it.memoryClass}MB largeMemoryClass=${it.largeMemoryClass}MB " }.orEmpty()
        return "${classes}heap=${usedMb}/${maxHeapMb}MB"
    }

    private const val MB = 1024L * 1024L
}
