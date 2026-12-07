package com.xstreaming.stream.ui

import com.xstreaming.input.PointerInput
import com.xstreaming.stream.ConnectPhase
import com.xstreaming.stream.StreamState
import com.xstreaming.stream.TouchAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamUiModelTest {

    @Test
    fun handshakePhaseFollowsTheSession() {
        assertEquals(HandshakePhase.QUEUE, HandshakePhase.of(StreamState.Queued(3)))
        assertEquals(HandshakePhase.HANDSHAKE, HandshakePhase.of(StreamState.Connecting(ConnectPhase.PROVISIONING)))
        assertEquals(HandshakePhase.NEGOTIATING, HandshakePhase.of(StreamState.Connecting(ConnectPhase.ICE)))
        assertEquals(HandshakePhase.STARTING, HandshakePhase.of(StreamState.Connecting(ConnectPhase.WAITING_FOR_VIDEO)))
        assertNull(HandshakePhase.of(StreamState.Streaming))
        assertNull(HandshakePhase.of(StreamState.Failed("x")))
    }

    @Test
    fun queueEtaMinutesRoundsUpAndHidesWhenUnknown() {
        assertEquals(3, queueEtaMinutes(StreamState.Queued(position = 5, etaSeconds = 180)))
        assertEquals(3, queueEtaMinutes(StreamState.Queued(position = 5, etaSeconds = 121)))
        assertEquals(1, queueEtaMinutes(StreamState.Queued(position = 2, etaSeconds = 1)))
        assertNull(queueEtaMinutes(StreamState.Queued(position = null)))
        assertNull(queueEtaMinutes(StreamState.Queued(position = 5, etaSeconds = 0)))
        assertNull(queueEtaMinutes(StreamState.Streaming))
    }

    @Test
    fun queueEtaMatchesTheNotificationEstimate() {
        // The session stores GfnQueue's estimate (minutes) * 60 in the state.
        val minutes = com.xstreaming.stream.gfn.GfnQueue.estimateEtaMinutes(10)
        assertEquals(minutes, queueEtaMinutes(StreamState.Queued(10, minutes * 60)))
    }

    @Test
    fun videoFormatCyclesThroughEveryOption() {
        var format = VideoFormat.AUTO
        val seen = mutableListOf<String>()
        repeat(VideoFormat.OPTIONS.size) {
            seen += format
            format = VideoFormat.next(format)
        }
        assertEquals(VideoFormat.OPTIONS, seen)
        assertEquals(VideoFormat.AUTO, format)
        assertEquals(VideoFormat.AUTO, VideoFormat.next("unknown"))
        assertEquals(21f / 9f, VideoFormat.aspectRatio("21:9"), 1e-4f)
        assertEquals(0f, VideoFormat.aspectRatio("Zoom"), 0f)
    }

    @Test
    fun videoRectLetterboxesAndHonoursPosition() {
        // 2400x1080 phone, 16:9 stream: pillarboxed, full height.
        val wide = resolveVideoRect(2400f, 1080f, "", ScreenPosition.CENTER)
        assertEquals(1920f, wide.width, 0.5f)
        assertEquals(240f, wide.x, 0.5f)
        assertEquals(0f, wide.y, 0.5f)
        // 4:3 tablet: letterboxed, the free space goes below/above per position.
        val top = resolveVideoRect(1600f, 1200f, "", ScreenPosition.TOP)
        assertEquals(900f, top.height, 0.5f)
        assertEquals(0f, top.y, 0.5f)
        val bottom = resolveVideoRect(1600f, 1200f, "", ScreenPosition.BOTTOM)
        assertEquals(300f, bottom.y, 0.5f)
        val center = resolveVideoRect(1600f, 1200f, "", ScreenPosition.CENTER)
        assertEquals(150f, center.y, 0.5f)
        // Stretch fills.
        assertEquals(VideoRect(0f, 0f, 1600f, 1200f), resolveVideoRect(1600f, 1200f, "Stretch", ScreenPosition.TOP))
    }

    @Test
    fun normaliseClampsToTheRect() {
        val rect = VideoRect(100f, 0f, 200f, 100f)
        assertEquals(0.5f to 0.5f, normalizeInRect(rect, 200f, 50f))
        assertEquals(0f to 1f, normalizeInRect(rect, 0f, 500f))
    }

    @Test
    fun slidersKeepOneDecimal() {
        assertEquals(0.7f, roundVolume(0.66f), 0f)
        assertEquals(1f, roundVolume(1.4f), 0f)
        assertEquals(0.5f, roundMouseSensitivity(0.1f), 0f)
        assertEquals(1.4f, roundMouseSensitivity(1.43f), 0f)
    }

    @Test
    fun gameTimeWarnsOncePerThresholdAndCountsDown() {
        val w = GameTimeWarnings()
        assertNull(w.check(0))
        w.onReport(secondsLeft = 700, active = true, nowMs = 0)
        assertNull(w.check(0))
        assertEquals(10, w.check(100_000)) // 600 s left
        assertNull(w.check(101_000))
        assertEquals(5, w.check(400_000)) // 300 s left
        // A fresh report above a threshold re-arms it.
        w.onReport(secondsLeft = 650, active = true, nowMs = 400_000)
        assertNull(w.check(420_000)) // 630 s left
        assertEquals(10, w.check(450_000))
        // A paused clock does not count down or warn.
        w.onReport(secondsLeft = 30, active = false, nowMs = 0)
        assertNull(w.check(10_000))
    }

    @Test
    fun menuLongPressFiresOnceAndSuppressesMenuUntilReleased() {
        val m = MenuLongPress(holdMs = 2_000)
        assertFalse(m.update(true, 0))
        assertFalse(m.update(true, 1_999))
        assertFalse(m.suppressMenu)
        assertTrue(m.update(true, 2_000))
        assertTrue(m.suppressMenu)
        assertFalse(m.update(true, 5_000))
        assertFalse(m.update(false, 5_100))
        assertFalse(m.suppressMenu)
    }

    @Test
    fun perfFormatting() {
        assertEquals("1920x1080(HQ + FSR)", formatResolution(1920, 1080, fsr = true, hq = true))
        assertEquals("1280x720", formatResolution(1280, 720, fsr = false, hq = false))
        assertEquals("-1", formatResolution(0, 0, fsr = false, hq = false))
        assertEquals("23ms", formatStat(22.6, suffix = "ms"))
        assertEquals("20.3 Mbps", formatStat(20.31, decimals = 1, suffix = " Mbps"))
        assertEquals("-1", formatStat(0.0))
    }

    @Test
    fun trackpadMovesAndTaps() {
        val t = MouseTrackpad(sensitivity = 2f)
        // Quick still tap = left click.
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 0)
        assertEquals(
            listOf(PointerInput(buttons = MouseButtonBits.LEFT), PointerInput(buttons = 0)),
            t.onUp(100),
        )
        // Drag moves the cursor and is not a click.
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 1_000)
        assertEquals(listOf(PointerInput(dx = 10f, dy = 4f)), t.onMove(listOf(TouchPoint(0, 15f, 12f))))
        t.onMove(listOf(TouchPoint(0, 40f, 12f)))
        assertTrue(t.onUp(1_100).isEmpty())
    }

    @Test
    fun trackpadLongTapIsARightClick() {
        val t = MouseTrackpad()
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 2_000)
        assertTrue(t.onLongTapTimeout(2_300, fingers = 1).isEmpty())
        assertEquals(
            listOf(PointerInput(buttons = MouseButtonBits.RIGHT), PointerInput(buttons = 0)),
            t.onLongTapTimeout(2_500, fingers = 1),
        )
        // Once, and lifting afterwards is not a click.
        assertTrue(t.onLongTapTimeout(2_600, fingers = 1).isEmpty())
        assertTrue(t.onUp(3_000).isEmpty())
    }

    @Test
    fun trackpadLongTapNeedsAStillSingleFinger() {
        val t = MouseTrackpad()
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 0)
        t.onMove(listOf(TouchPoint(0, 40f, 10f)))
        assertTrue(t.onLongTapTimeout(600, fingers = 1).isEmpty())
        t.onUp(700)
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 5_000)
        assertTrue(t.onLongTapTimeout(5_600, fingers = 2).isEmpty())
    }

    @Test
    fun trackpadTapThenTouchAgainDragsWithTheLeftButton() {
        val t = MouseTrackpad(sensitivity = 2f)
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 0)
        t.onUp(100)
        // Touch again within the window: left goes down at once.
        assertEquals(listOf(PointerInput(buttons = MouseButtonBits.LEFT)), t.onDown(listOf(TouchPoint(0, 10f, 10f)), 250))
        assertEquals(
            listOf(PointerInput(dx = 40f, dy = 0f, buttons = MouseButtonBits.LEFT)),
            t.onMove(listOf(TouchPoint(0, 30f, 10f))),
        )
        // Holding still while the button is down is not a right click.
        assertTrue(t.onLongTapTimeout(900, fingers = 1).isEmpty())
        assertEquals(listOf(PointerInput(buttons = 0)), t.onUp(1_000))
        // A touch after the window starts a normal gesture again.
        assertTrue(t.onDown(listOf(TouchPoint(0, 10f, 10f)), 3_000).isEmpty())
    }

    @Test
    fun trackpadStillSecondTapIsADoubleClick() {
        val t = MouseTrackpad()
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 0)
        t.onUp(80)
        assertEquals(listOf(PointerInput(buttons = MouseButtonBits.LEFT)), t.onDown(listOf(TouchPoint(0, 10f, 10f)), 200))
        assertEquals(listOf(PointerInput(buttons = 0)), t.onUp(260))
    }

    @Test
    fun trackpadTwoFingerTapDoesNothingAndDragScrolls() {
        val t = MouseTrackpad()
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 0)
        t.onMove(listOf(TouchPoint(0, 10f, 10f), TouchPoint(1, 50f, 10f)))
        assertTrue(t.onUp(120).isEmpty())
        t.onDown(listOf(TouchPoint(0, 10f, 10f)), 1_000)
        t.onMove(listOf(TouchPoint(0, 10f, 10f), TouchPoint(1, 50f, 10f)))
        assertEquals(
            listOf(PointerInput(wheel = 6f)),
            t.onMove(listOf(TouchPoint(0, 10f, 16f), TouchPoint(1, 50f, 16f))),
        )
        // Back to one finger: no jump from the other finger's position.
        assertTrue(t.onMove(listOf(TouchPoint(1, 50f, 16f))).isEmpty())
        assertTrue(t.onUp(1_500).isEmpty())
    }

    @Test
    fun trackpadCancelReleasesAHeldButton() {
        val t = MouseTrackpad()
        t.onDown(listOf(TouchPoint(0, 0f, 0f)), 0)
        t.onUp(50)
        t.onDown(listOf(TouchPoint(0, 0f, 0f)), 200)
        assertEquals(listOf(PointerInput(buttons = 0)), t.cancel())
        assertTrue(t.cancel().isEmpty())
    }

    @Test
    fun nativeTouchOnlyStartsOnThePicture() {
        val tracker = NativeTouchTracker()
        tracker.rect = VideoRect(100f, 0f, 200f, 100f)
        assertTrue(tracker.onPointerDown(TouchPoint(0, 50f, 50f)).isEmpty())
        val down = tracker.onPointerDown(TouchPoint(1, 200f, 50f)).single()
        assertEquals(TouchAction.DOWN, down.action)
        assertEquals(0.5f, down.x, 1e-4f)
        // Only the finger that landed on the picture is followed, clamped.
        val moves = tracker.onMove(listOf(TouchPoint(0, 60f, 50f), TouchPoint(1, 400f, 50f)))
        assertEquals(1, moves.size)
        assertEquals(1f, moves[0].x, 1e-4f)
        assertTrue(tracker.onPointerUp(TouchPoint(0, 60f, 50f)).isEmpty())
        assertEquals(TouchAction.UP, tracker.onPointerUp(TouchPoint(1, 300f, 50f)).single().action)
        tracker.onPointerDown(TouchPoint(2, 150f, 10f))
        assertEquals(listOf(2), tracker.cancel().map { it.pointerId })
        assertTrue(tracker.cancel().isEmpty())
    }
}
