package com.xstreaming.core.diag

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xstreaming.AppDebugLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class LogDownloadTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "app_debug.log").delete()
    }

    @Test
    fun fileNameKeepsTheExportNaming() {
        assertEquals("xstreaming_app_debug_1796603464806.log", LogDownload.fileName(1796603464806L))
    }

    @Test
    fun emptyLogHasNothingToSave() {
        assertNull(LogDownload.redactedLog(context))
    }

    @Test
    fun savedTextIsRedacted() {
        // A line written by a path that bypasses Diagnostics' own redaction (AppUpdater does this).
        AppDebugLog.log(context, "UpdateManager", "request failed Authorization: Bearer abc.def.ghi")
        AppDebugLog.log(context, "startup", "app 2.9.1 (1)")

        val text = LogDownload.redactedLog(context)!!

        assertFalse(text.contains("abc.def.ghi"))
        assertTrue(text.contains("app 2.9.1 (1)"))
    }

    @Test
    fun savesDirectlyOnApi29AndAbove() {
        assertTrue(LogDownload.canSaveDirectly(29))
        assertTrue(LogDownload.canSaveDirectly(33))
        assertTrue(LogDownload.canSaveDirectly()) // Robolectric runs API 33 here (robolectric.properties)
    }

    @Test
    fun asksForALocationBelowApi29() {
        assertFalse(LogDownload.canSaveDirectly(28))
        assertFalse(LogDownload.canSaveDirectly(26))
    }

    @Test
    fun deletesTheCopiesTheShareVersionLeftBehind() {
        val exports = File(context.cacheDir, "exports").apply { mkdirs() }
        File(exports, "xstreaming_app_debug_1.log").writeText("old")

        LogDownload.deleteLegacyShareCopies(context)

        assertFalse(exports.exists())
    }
}
