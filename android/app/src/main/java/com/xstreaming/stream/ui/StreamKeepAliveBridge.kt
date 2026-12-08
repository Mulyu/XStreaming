package com.xstreaming.stream.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.xstreaming.StreamKeepAliveService

/**
 * Kotlin side of StreamKeepAliveModule (the RN bridge), for the stream
 * screen. Same calls and the same fallbacks; every call is best effort and
 * never throws, as the RN screen used them.
 */
internal class StreamKeepAliveBridge(context: Context) {
    private val appContext = context.applicationContext

    /** Foreground service with a notification, for the connecting phase. */
    fun start(title: String, text: String, disconnectLabel: String, deadlineEpochMs: Long = 0L) {
        try {
            StreamKeepAliveService.start(appContext, title, text, disconnectLabel, deadlineEpochMs)
        } catch (_: Exception) {
            // ForegroundServiceStartNotAllowedException from the background (Android 12+):
            // at least show the notification.
            safe { StreamKeepAliveService.updateNotification(appContext, title, text, disconnectLabel) }
        }
    }

    fun update(title: String, text: String, disconnectLabel: String) =
        safe { StreamKeepAliveService.updateNotification(appContext, title, text, disconnectLabel) }

    /** Runs the service without a notification while still in the foreground, so [promote] works later. */
    fun arm() = safe { StreamKeepAliveService.arm(appContext) }

    fun promote(title: String, text: String, disconnectLabel: String, deadlineEpochMs: Long) {
        val instance = StreamKeepAliveService.getInstance()
        if (instance != null) {
            safe { instance.promote(title, text, disconnectLabel, deadlineEpochMs) }
        } else {
            start(title, text, disconnectLabel, deadlineEpochMs)
        }
    }

    fun demote() = safe { StreamKeepAliveService.getInstance()?.demote() }

    fun stop() = safe { StreamKeepAliveService.stop(appContext) }

    fun notifyReady(title: String, text: String) = safe { StreamKeepAliveService.notifyReady(appContext, title, text) }

    fun cancelReady() = safe { StreamKeepAliveService.cancelReady(appContext) }

    /**
     * Routes the notification's Disconnect action and taps to this screen
     * instead of the RN MainActivity. Pass null to give them back.
     */
    fun attach(activity: Activity?, onDisconnect: Runnable?) {
        StreamKeepAliveService.setLaunchActivity(activity?.javaClass)
        StreamKeepAliveService.setDisconnectListener(onDisconnect)
    }

    fun isIgnoringBatteryOptimizations(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm != null && pm.isIgnoringBatteryOptimizations(appContext.packageName)
        } catch (_: Exception) {
            true
        }
    }

    @SuppressLint("BatteryLife")
    fun requestDisableBatteryOptimization() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            appContext.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:${appContext.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
            safe {
                appContext.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    private inline fun safe(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
        }
    }
}
