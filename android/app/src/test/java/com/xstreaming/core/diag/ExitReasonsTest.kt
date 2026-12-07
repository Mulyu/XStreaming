package com.xstreaming.core.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** The previous-exit report: names, formatting, which exits are new, and the tombstone summary. */
class ExitReasonsTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun record(
        timestamp: Long = 1_796_617_200_000, // 2026-12-07 04:20:00 UTC
        reason: Int = 5,
        status: Int = 11,
        importance: Int = 100,
        description: String? = "signal 11",
    ) = ExitRecord(timestamp, 4321, "com.xstreaming", reason, status, importance, description, 120_000, 340_000)

    @Test fun namesTheReasonAndFallsBackForNewOnes() {
        assertEquals("CRASH_NATIVE", ExitReasons.reasonName(5))
        assertEquals("LOW_MEMORY", ExitReasons.reasonName(3))
        assertEquals("REASON_99", ExitReasons.reasonName(99))
        assertEquals("CANT_SAVE_STATE", ExitReasons.importanceName(350))
        assertEquals("CACHED", ExitReasons.importanceName(400))
    }

    @Test fun readsTheStatusAsASignalOrAnExitCode() {
        assertEquals("signal 11 (SIGSEGV)", ExitReasons.statusText(5, 11))
        assertEquals("signal 6 (SIGABRT)", ExitReasons.statusText(5, 6))
        assertEquals("signal 9 (SIGKILL)", ExitReasons.statusText(2, 9))
        assertEquals("signal 40", ExitReasons.statusText(2, 40))
        assertEquals("exit code 1", ExitReasons.statusText(4, 1))
        assertEquals("status 0", ExitReasons.statusText(3, 0))
    }

    @Test fun formatsOneLineWithEveryField() {
        val line = ExitReasons.format(record(), utc)
        assertEquals(
            "previous process ended at 2026-12-07 04:20:00: CRASH_NATIVE, signal 11 (SIGSEGV), FOREGROUND, " +
                "pid=4321 com.xstreaming, pss=120000KB rss=340000KB desc=\"signal 11\"",
            line,
        )
    }

    @Test fun leavesOutAMissingDescription() {
        assertFalse(ExitReasons.format(record(description = null), utc).contains("desc="))
        assertFalse(ExitReasons.format(record(description = "  "), utc).contains("desc="))
    }

    @Test fun backgroundKillsAreRecognisableByImportance() {
        val killed = ExitReasons.format(record(reason = 3, status = 0, importance = 400, description = "low mem"), utc)
        assertTrue(killed.contains("LOW_MEMORY"))
        assertTrue(killed.contains("CACHED"))
    }

    @Test fun onlyNativeCrashesAndAnrsGetATrace() {
        assertTrue(ExitReasons.wantsTrace(5))
        assertTrue(ExitReasons.wantsTrace(6))
        assertFalse(ExitReasons.wantsTrace(4))
        assertFalse(ExitReasons.wantsTrace(10))
    }

    @Test fun keepsOnlyExitsNewerThanTheLastLoggedOldestFirst() {
        val records = listOf(record(timestamp = 300), record(timestamp = 100), record(timestamp = 200), record(timestamp = 50))
        val fresh = ExitReasons.newerThan(records, 100) { it.timestamp }
        assertEquals(listOf(200L, 300L), fresh.map { it.timestamp })
        assertTrue(ExitReasons.newerThan(records, 300) { it.timestamp }.isEmpty())
        assertEquals(4, ExitReasons.newerThan(records, 0) { it.timestamp }.size)
    }

    @Test fun extractsPrintableRunsLikeTheStringsTool() {
        val bytes = byteArrayOf(0x00, 0x01) + "abc".toByteArray() + byteArrayOf(0x00) +
            "libwebrtc.so".toByteArray() + byteArrayOf(0x7F, 0x0A) + "tab\there".toByteArray() + byteArrayOf(0x00)
        assertEquals(listOf("libwebrtc.so", "tab\there"), ExitReasons.printableStrings(bytes))
        assertEquals(listOf("abc", "libwebrtc.so", "tab\there"), ExitReasons.printableStrings(bytes, minLength = 3))
        assertTrue(ExitReasons.printableStrings(ByteArray(0)).isEmpty())
    }

    @Test fun traceSummaryKeepsTheHeaderAndTheLinesThatNameTheCrash() {
        val strings = buildList {
            repeat(8) { add("header line $it") }
            add("random memory word")
            add("signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)")
            add("xyzzy")
            add("#00 pc 0000000000123 /data/app/lib/arm64/libjingle_peerconnection_so.so (Java_org_webrtc_Foo)")
            add("#01 pc 0000000000456 /apex/com.android.art/lib64/libart.so")
            add("another random word")
        }
        val summary = ExitReasons.summarizeTrace(strings)
        assertTrue(summary.startsWith("header line 0"))
        assertTrue(summary.contains("header line 7"))
        assertTrue(summary.contains("SIGSEGV"))
        assertTrue(summary.contains("libjingle_peerconnection_so"))
        assertTrue(summary.contains("libart.so"))
        assertFalse(summary.contains("random memory word"))
        assertFalse(summary.contains("xyzzy"))
    }

    @Test fun traceSummaryCutsLongLinesAndIgnoresDumpsThatAreNotFrames() {
        val token = "x".repeat(400)
        val strings = List(8) { "head $it" } + listOf(
            "dump $token", // a memory dump word: not a frame
            "frame libfoo.so $token", // a frame line, cut short
        )
        val summary = ExitReasons.summarizeTrace(strings)
        assertFalse(summary.contains("dump "))
        val frame = summary.lines().single { it.startsWith("frame") }
        assertEquals(160, frame.length)
        val longHead = ExitReasons.summarizeTrace(listOf("h".repeat(300)))
        assertEquals(100, longHead.length)
    }

    @Test fun traceSummaryDropsConsecutiveRepeatsAndStaysWithinTheBudget() {
        val repeated = ExitReasons.summarizeTrace(List(30) { "same line" })
        assertEquals("same line", repeated)

        val many = List(500) { "frame $it libfoo.so" }
        val byLines = ExitReasons.summarizeTrace(many, maxLines = 20)
        assertEquals(21, byLines.lines().size) // 20 lines and the marker
        assertTrue(byLines.endsWith("...(truncated)"))

        val byChars = ExitReasons.summarizeTrace(many, maxChars = 200)
        assertTrue(byChars.length <= 200 + "...(truncated)".length + 1)
        assertTrue(byChars.endsWith("...(truncated)"))
    }

    @Test fun anEmptyTraceSummarisesToNothing() {
        assertEquals("", ExitReasons.summarizeTrace(emptyList()))
    }
}
