package com.xstreaming.stream.ui

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log

/**
 * Decides when a thermal status change deserves a warning. Warn-only: nothing
 * about the stream quality is changed. It warns once when the device reaches
 * SEVERE or worse, and again only after it has cooled below SEVERE and heated
 * up once more, so a hovering temperature does not nag.
 */
internal class ThermalWarningGate {
    private var warned = false

    /** True when [status] (a PowerManager.THERMAL_STATUS_* value) should show the warning now. */
    fun onStatus(status: Int): Boolean {
        if (status < WARN_STATUS) {
            warned = false
            return false
        }
        if (warned) return false
        warned = true
        return true
    }

    companion object {
        /** PowerManager.THERMAL_STATUS_SEVERE; a literal so it is usable below API 29. */
        const val WARN_STATUS = 3
    }
}

/** Reports high device temperature through [onWarn] while watching (API 29+; a no-op below). */
internal class ThermalWatcher(context: Context, private val onWarn: () -> Unit) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val gate = ThermalWarningGate()
    private var listener: Any? = null

    private companion object {
        const val TAG = "ThermalWatcher"
    }

    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || listener != null) return
        val pm = powerManager ?: return
        try {
            val l = PowerManager.OnThermalStatusChangedListener { status -> if (gate.onStatus(status)) onWarn() }
            // Delivered on the main thread, which is where the stream screen lives.
            pm.addThermalStatusListener(l)
            listener = l
        } catch (e: Exception) {
            Log.w(TAG, "could not watch thermal status", e)
        }
    }

    fun stop() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val l = listener as? PowerManager.OnThermalStatusChangedListener ?: return
        listener = null
        try {
            powerManager?.removeThermalStatusListener(l)
        } catch (e: Exception) {
            Log.w(TAG, "could not stop watching thermal status", e)
        }
    }
}
