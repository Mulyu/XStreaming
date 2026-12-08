package com.xstreaming.gfn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GfnTimerNotificationTest {

    @Test
    fun parsesACodeWithSecondsLeft() {
        val n = GfnTimerNotification.parse("""{"timerNotification":{"code":1,"secondsLeft":300}}""")
        assertEquals(GfnTimerNotification(1, 300L), n)
        assertEquals(GfnTimerKind.LIMIT, n?.kind)
    }

    @Test
    fun secondsLeftIsOptionalAndLenient() {
        assertNull(GfnTimerNotification.parse("""{"timerNotification":{"code":6}}""")?.secondsLeft)
        // Numbers as strings or with decimals, as a loose server may send them.
        assertEquals(90L, GfnTimerNotification.parse("""{"timerNotification":{"code":"6","secondsLeft":"90"}}""")?.secondsLeft)
        assertEquals(59L, GfnTimerNotification.parse("""{"timerNotification":{"code":2,"secondsLeft":59.9}}""")?.secondsLeft)
        // A negative or unreadable value counts as unknown.
        assertNull(GfnTimerNotification.parse("""{"timerNotification":{"code":2,"secondsLeft":-5}}""")?.secondsLeft)
        assertNull(GfnTimerNotification.parse("""{"timerNotification":{"code":2,"secondsLeft":"soon"}}""")?.secondsLeft)
    }

    @Test
    fun codesMapToTheirKind() {
        fun kind(code: Int) = GfnTimerNotification(code, null).kind
        assertEquals(GfnTimerKind.LIMIT, kind(1))
        assertEquals(GfnTimerKind.LIMIT, kind(2))
        assertEquals(GfnTimerKind.IDLE, kind(4))
        assertEquals(GfnTimerKind.MAX, kind(6))
        assertNull(kind(3))
        assertNull(kind(0))
        assertNull(kind(99))
    }

    @Test
    fun anythingElseIsNullAndNeverThrows() {
        assertNull(GfnTimerNotification.parse(""))
        assertNull(GfnTimerNotification.parse("not json"))
        assertNull(GfnTimerNotification.parse("{"))
        assertNull(GfnTimerNotification.parse("[1,2,3]"))
        assertNull(GfnTimerNotification.parse("""{"other":{"code":1}}"""))
        assertNull(GfnTimerNotification.parse("""{"timerNotification":"x"}"""))
        assertNull(GfnTimerNotification.parse("""{"timerNotification":{"secondsLeft":10}}"""))
        assertNull(GfnTimerNotification.parse("""{"timerNotification":{"code":null}}"""))
    }

    @Test
    fun decodeTextAcceptsUtf8AndRejectsOtherBytes() {
        assertEquals("""{"a":"é"}""", GfnControlMessages.decodeText("""{"a":"é"}""".toByteArray(Charsets.UTF_8)))
        assertNull(GfnControlMessages.decodeText(byteArrayOf(0x7b, 0xC3.toByte(), 0x28, 0x7d)))
    }

    @Test
    fun describeRedactsTextAndShowsHexForBinary() {
        val text = """{"token":"abc123secret","timerNotification":{"code":1}}"""
        val line = GfnControlMessages.describe("control_channel", text.toByteArray(), text)
        assertTrue(line.startsWith("channel=control_channel len="))
        assertFalse(line.contains("abc123secret"))
        assertTrue(line.contains("timerNotification"))

        val binary = GfnControlMessages.describe("stats_channel", byteArrayOf(1, 2, 0x7f, 0x10), null)
        assertEquals("channel=stats_channel len=4 hex=01027f10", binary)

        val long = "x".repeat(500)
        assertTrue(GfnControlMessages.describe("c", long.toByteArray(), long).length < 260)
    }

    @Test
    fun timerMessagesAreLoggedInFullSoTheirFieldsCanBeRead() {
        // A real device sent a ~700 character SESSION_LENGTH_TIMER customMessage; the 200
        // character preview hid every field of it.
        val text = "{\"customMessage\":\"{\\\"messageType\\\":\\\"SESSION_LENGTH_TIMER\\\"}\"," + "\"pad\":\"" + "y".repeat(700) + "\"}"
        val line = GfnControlMessages.describe("control_channel", text.toByteArray(), text)
        assertTrue(line.length > 700)
        assertTrue(line.contains("y".repeat(700)))

        val plain = "{\"other\":\"" + "z".repeat(700) + "\"}"
        assertTrue(GfnControlMessages.describe("control_channel", plain.toByteArray(), plain).length < 260)
    }

    @Test
    fun logSamplingKeepsTheFirstMessagesTimersAndASample() {
        val log = GfnControlMessageLog(firstN = 3, sampleEvery = 10)
        // The first three of a channel are always logged.
        assertTrue(log.shouldLog("a", "x"))
        assertTrue(log.shouldLog("a", "x"))
        assertTrue(log.shouldLog("a", "x"))
        // Then quiet, except for timers and every 10th.
        assertFalse(log.shouldLog("a", "x"))
        assertTrue(log.shouldLog("a", """{"timerNotification":{"code":1}}"""))
        assertFalse(log.shouldLog("a", null))
        // Channels count separately.
        assertTrue(log.shouldLog("b", "x"))
        // The 10th message of "a" (counted from 1) is the sample.
        var logged = 0
        repeat(4) { if (log.shouldLog("a", "x")) logged++ }
        assertEquals(1, logged)
    }
}
