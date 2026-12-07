package com.xstreaming.platform

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xstreaming.platform.update.AppUpdater
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** The Settings "Check for updates" path of [AppUpdater]: one release lookup, three outcomes. */
@RunWith(RobolectricTestRunner::class)
class AppUpdaterManualCheckTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun releaseJson(build: Int) =
        """[{"tag_name":"latest","name":"Latest APK (build $build)","html_url":"https://example.test/r",""" +
            """"body":"notes","assets":[{"name":"xs-universal-release.apk","browser_download_url":"https://dl/x.apk"}]}]"""

    private fun updater(currentBuild: Int, respond: (okhttp3.Request) -> Response): AppUpdater {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { respond(it.request()) }).build()
        return AppUpdater(context, client, currentBuild)
    }

    private fun ok(request: okhttp3.Request, body: String, code: Int = 200) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("stub")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    @Test fun reportsANewerBuildAndPublishesItForTheUpdateDialog() = runBlocking {
        val updater = updater(100) { ok(it, releaseJson(120)) }
        val result = updater.checkManually()
        assertTrue(result is AppUpdater.ManualCheck.Available)
        assertEquals(120, (result as AppUpdater.ManualCheck.Available).info.remoteBuild)
        // The app-wide UpdatePrompt watches this state, so the usual dialog opens.
        val state = updater.state.value
        assertTrue(state is AppUpdater.State.Available)
        assertEquals(120, (state as AppUpdater.State.Available).info.remoteBuild)
    }

    @Test fun saysUpToDateWhenNothingIsNewer() = runBlocking {
        val updater = updater(120) { ok(it, releaseJson(120)) }
        assertEquals(AppUpdater.ManualCheck.UpToDate, updater.checkManually())
        assertEquals(AppUpdater.State.Idle, updater.state.value)
    }

    @Test fun reportsFailureForHttpErrorsAndNetworkErrorsInsteadOfUpToDate() = runBlocking {
        val httpError = updater(100) { ok(it, "{}", code = 500) }
        assertEquals(AppUpdater.ManualCheck.Failed, httpError.checkManually())
        val offline = updater(100) { throw IOException("offline") }
        assertEquals(AppUpdater.ManualCheck.Failed, offline.checkManually())
        assertEquals(AppUpdater.State.Idle, offline.state.value)
    }

    @Test fun aNewerBuildWithNoUsableApkIsAFailureNotAnAllClear() = runBlocking {
        val noApk = updater(100) {
            ok(it, """[{"tag_name":"latest","name":"Latest APK (build 120)","html_url":"u","body":"","assets":[]}]""")
        }
        assertEquals(AppUpdater.ManualCheck.Failed, noApk.checkManually())
    }

    @Test fun doesNotReplaceARunningDownloadWithTheDialog() = runBlocking {
        val updater = updater(100) { ok(it, releaseJson(120)) }
        // Start an install that waits for the user to grant "unknown apps": a busy state.
        updater.checkManually()
        val info = (updater.state.value as AppUpdater.State.Available).info
        updater.downloadAndInstall(this, info)
        val busy = updater.state.value
        assertTrue(busy is AppUpdater.State.PermissionRequired || busy is AppUpdater.State.Downloading)
        val result = updater.checkManually()
        assertTrue(result is AppUpdater.ManualCheck.InProgress)
        assertEquals(busy, updater.state.value)
        updater.dismiss()
    }

    @Test fun theStartupCheckStillSeesNullForNothingNewer() = runBlocking {
        assertEquals(null, updater(120) { ok(it, releaseJson(120)) }.check())
        assertEquals(null, updater(100) { throw IOException("offline") }.check())
        assertEquals(120, updater(100) { ok(it, releaseJson(120)) }.check()!!.remoteBuild)
    }
}
