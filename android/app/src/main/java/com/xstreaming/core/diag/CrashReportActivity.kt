package com.xstreaming.core.diag

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.xstreaming.AppDebugLog

/**
 * Shows the tail of the app log on a plain-View screen of its own (separate process ":crash"),
 * so a crash that happens before the first Compose screen can still be read on a TV, where
 * logcat is out of reach. Opened by the uncaught-exception handler, or on the next start after a
 * native crash. Deliberately no Compose, no MMKV, nothing from the app's own startup.
 */
class CrashReportActivity : Activity() {
    private lateinit var body: TextView
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(48, 32, 48, 32)
        }
        root.addView(TextView(this).apply {
            text = "AnyStreaming crash report (the app log, newest last)"
            setTextColor(Color.WHITE)
            textSize = 20f
        })
        val buttons = LinearLayout(this).apply { gravity = Gravity.START }
        val reload = Button(this).apply { text = "Reload"; setOnClickListener { load() } }
        val restart = Button(this).apply { text = "Restart app"; setOnClickListener { restartApp() } }
        buttons.addView(reload)
        buttons.addView(restart)
        root.addView(buttons)
        body = TextView(this).apply {
            setTextColor(Color.LTGRAY)
            typeface = Typeface.MONOSPACE
            textSize = 13f
            isFocusable = true
            isFocusableInTouchMode = true
        }
        root.addView(
            ScrollView(this).apply { addView(body) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        setContentView(root)
        load()
        // The previous process's exit record is written to the log a moment after the app starts.
        handler.postDelayed({ load() }, 2500)
        body.requestFocus()
    }

    private fun load() {
        val text = try {
            AppDebugLog.read(this)
        } catch (e: Throwable) {
            "could not read the log: $e"
        }
        val tail = if (text.length > MAX_CHARS) "...\n" + text.takeLast(MAX_CHARS) else text
        body.text = tail.ifBlank { "(the log is empty)" }
        (body.parent as? ScrollView)?.post { (body.parent as ScrollView).fullScroll(View.FOCUS_DOWN) }
    }

    private fun restartApp() {
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(it)
        }
        finishAndRemoveTask()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val MAX_CHARS = 9000
        private const val PREFS = "diag_crash_report"
        private const val KEY_SHOWN = "native_shown_timestamp"
        private const val KEY_JAVA = "java_shown_at"
        private const val RECENT_MS = 10 * 60 * 1000L

        /** True in the ":crash" process: it must skip the app's own startup. */
        fun isCrashProcess(): Boolean {
            val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                android.app.Application.getProcessName()
            } else {
                // Before API 28 the process name is only in /proc/self/cmdline.
                try {
                    java.io.File("/proc/self/cmdline").readText().trim { it == '\u0000' || it.isWhitespace() }
                } catch (_: Throwable) {
                    null
                }
            }
            return name?.endsWith(":crash") == true
        }

        fun show(context: Context) {
            try {
                context.startActivity(
                    Intent(context, CrashReportActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                )
                // Marked only once the start went through, so the next launch retries otherwise.
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong(KEY_JAVA, System.currentTimeMillis()).commit()
            } catch (_: Throwable) {
                // Showing the report must never hide the crash itself.
            }
        }

        /**
         * A native crash (or a failed start) can't show anything itself: the next start does,
         * once per exit record. Never throws.
         */
        fun showIfLastRunCrashedNatively(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            try {
                val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val info = manager.getHistoricalProcessExitReasons(context.packageName, 0, 5)
                    .firstOrNull { it.processName == context.packageName } ?: return
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (info.timestamp <= prefs.getLong(KEY_SHOWN, 0L)) return
                if (System.currentTimeMillis() - info.timestamp > RECENT_MS) return
                val native = info.reason == 5 || info.reason == 7 // CRASH_NATIVE, INITIALIZATION_FAILURE
                // A Java crash already opened the report from its own handler.
                val javaMissed = info.reason == 4 && info.timestamp > prefs.getLong(KEY_JAVA, 0L) + 5000
                if (!native && !javaMissed) return
                prefs.edit().putLong(KEY_SHOWN, info.timestamp).commit()
                show(context)
            } catch (_: Throwable) {
            }
        }
    }
}
