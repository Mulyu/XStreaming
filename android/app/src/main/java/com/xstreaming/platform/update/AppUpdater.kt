package com.xstreaming.platform.update

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.xstreaming.AppDebugLog
import com.xstreaming.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * In-app updater for the sideloaded build: checks the GitHub release, and on
 * request downloads the APK for this device's ABI and opens the system
 * installer. Kotlin counterpart of src/shared/lib/updater.ts (check) and
 * UpdateManagerModule.java (download + install), with no RN bridge.
 *
 * Screens observe [state]; [UpdatePrompt] is the stock UI for it.
 */
class AppUpdater(
    context: Context,
    http: OkHttpClient,
    private val currentBuild: Int = currentBuildNumber(context),
) {
    private val appContext = context.applicationContext

    // Release downloads are tens of MB over a redirect to a CDN: longer
    // timeouts than the shared API client's.
    private val http = http.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    sealed class State {
        object Idle : State()
        data class Available(val info: UpdateInfo) : State()

        /** [progress] is 0..1, or null when the server sent no length. */
        data class Downloading(val info: UpdateInfo, val downloadedBytes: Long, val totalBytes: Long, val progress: Float?) : State()

        /** The installer was opened (or will be, once the app is back in front). */
        data class Installing(val info: UpdateInfo) : State()

        /** The user must allow "install unknown apps"; the system page was opened. */
        data class PermissionRequired(val info: UpdateInfo) : State()

        data class Failed(val info: UpdateInfo, val message: String?) : State()
    }

    private val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutableState.asStateFlow()

    private var checked = false
    private var download: Job? = null

    // A finished download whose installer could not be opened because the app
    // was in the background (Android 10+ silently refuses an activity start
    // from there). Opened again by [onResume].
    @Volatile
    private var pendingApk: Pair<File, UpdateInfo>? = null

    /** Checks once per process, like the RN app's mount-time check. */
    suspend fun checkOnce() {
        if (checked) return
        checked = true
        check()?.let { mutableState.value = State.Available(it) }
    }

    /** Null when there's nothing newer or the release can't be read. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(RELEASES_URL)
                .header("Accept", "application/vnd.github+json")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                UpdateRelease.parse(body, currentBuild, Build.SUPPORTED_ABIS.toList())
            }
        } catch (e: Exception) {
            log("update check failed: $e")
            null
        }
    }

    fun dismiss() {
        download?.cancel()
        download = null
        mutableState.value = State.Idle
    }

    /** "Auto install": download [info]'s APK and open the installer. */
    fun downloadAndInstall(scope: CoroutineScope, info: UpdateInfo) {
        val apkUrl = info.apkUrl
        if (apkUrl.isNullOrEmpty()) {
            mutableState.value = State.Failed(info, "APK download URL is empty")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            openInstallPermissionSettings()
            mutableState.value = State.PermissionRequired(info)
            return
        }
        if (download?.isActive == true) return
        download = scope.launch {
            mutableState.value = State.Downloading(info, 0, 0, null)
            val apk = try {
                withContext(Dispatchers.IO) { downloadTo(apkUrl, info) }
            } catch (e: Exception) {
                log("auto update failed: $e")
                if (isActive) mutableState.value = State.Failed(info, e.message)
                return@launch
            }
            mutableState.value = State.Installing(info)
            if (isInForeground()) {
                openInstaller(apk, info)
            } else {
                log("app was not in front; will open the installer when it returns")
                pendingApk = apk to info
            }
        }
    }

    /** Call when the hosting Activity resumes. */
    fun onResume() {
        val (apk, info) = pendingApk ?: return
        pendingApk = null
        if (!apk.exists()) {
            log("app is back, but the downloaded APK is gone")
            mutableState.value = State.Failed(info, "Downloaded APK is gone")
            return
        }
        log("app is back; opening the installer for the finished download")
        openInstaller(apk, info)
    }

    private fun downloadTo(url: String, info: UpdateInfo): File {
        val dir = File(appContext.cacheDir, UPDATE_DIR_NAME)
        if (!dir.exists() && !dir.mkdirs()) error("Unable to create update cache directory")
        pendingApk = null
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }?.forEach { it.delete() }

        val file = File(dir, safeApkName(info.apkName))
        val startedAt = System.currentTimeMillis()
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) error("Download failed with HTTP ${response.code}")
                val body = response.body ?: error("Empty download")
                val total = body.contentLength()
                var downloaded = 0L
                var lastPercent = -1
                var lastUnknownEmit = 0L
                body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val percent = (downloaded * 100 / total).toInt()
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    mutableState.value = State.Downloading(
                                        info, downloaded, total, (downloaded.toFloat() / total).coerceAtMost(1f),
                                    )
                                }
                            } else if (downloaded - lastUnknownEmit >= UNKNOWN_TOTAL_EMIT_BYTES) {
                                lastUnknownEmit = downloaded
                                mutableState.value = State.Downloading(info, downloaded, total, null)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        log("download finished: ${file.length()} bytes in ${(System.currentTimeMillis() - startedAt) / 1000} s")
        return file
    }

    /** On failure the state turns to [State.Failed], whose dialog offers the manual download. */
    private fun openInstaller(apk: File, info: UpdateInfo) {
        try {
            val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.provider", apk)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            appContext.packageManager
                .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .forEach {
                    appContext.grantUriPermission(it.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            appContext.startActivity(intent)
            scheduleDelete(apk)
        } catch (e: Exception) {
            log("opening the installer failed: $e")
            mutableState.value = State.Failed(info, e.message)
        }
    }

    private fun scheduleDelete(apk: File) {
        CoroutineScope(Dispatchers.IO).launch {
            delay(INSTALL_CLEANUP_DELAY_MS)
            if (apk.exists()) apk.delete()
        }
    }

    private fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
        } catch (e: Exception) {
            log("opening the install permission page failed: $e")
        }
    }

    private fun isInForeground(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun log(message: String) {
        try {
            AppDebugLog.log(appContext, LOG_TAG, message)
        } catch (e: Exception) {
            Log.w(LOG_TAG, message)
        }
    }

    companion object {
        private const val RELEASES_URL = "https://api.github.com/repos/Mulyu/XStreaming/releases"
        private const val UPDATE_DIR_NAME = "updates" // res/xml/filepaths.xml shares it via FileProvider
        private const val INSTALL_CLEANUP_DELAY_MS = 10 * 60 * 1000L
        private const val UNKNOWN_TOTAL_EMIT_BYTES = 512 * 1024L
        private const val LOG_TAG = "UpdateManager"

        /**
         * This build's CI run number. RN reads it from src/shared/lib/buildInfo.ts,
         * which CI overwrites before building; the native value is the
         * platform_build_number resource, which CI has to stamp the same way
         * before the Kotlin app ships (0 = local build, any release is newer).
         */
        fun currentBuildNumber(context: Context): Int =
            context.resources.getInteger(R.integer.platform_build_number)

        fun safeApkName(apkName: String?): String {
            var name = apkName?.trim().orEmpty().ifEmpty { "xstreaming-update.apk" }
            name = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            if (!name.lowercase().endsWith(".apk")) name += ".apk"
            return name
        }
    }
}
