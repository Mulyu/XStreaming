package com.xstreaming.stream.ui

import com.xstreaming.stream.SessionTimerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionClockTest {

    private fun sec(n: Long) = n * 1000L

    @Test
    fun showsNothingUntilTheServiceReportsATime() {
        val clock = SessionClock()
        assertNull(clock.display(sec(5)))
        assertNull(clock.display(sec(5_000)))
        // A warning without seconds changes nothing: there is still no time to show.
        clock.onSessionTimer(SessionTimerKind.LIMIT, null, sec(10))
        assertNull(clock.display(sec(20)))
    }

    @Test
    fun aGameTimeReportCountsDownLocallyAndIsResyncedByTheNext() {
        val clock = SessionClock()
        clock.onGameTime(1800, active = true, nowMs = sec(10))
        val a = clock.display(sec(70))!!
        assertEquals(SessionClockMode.REMAINING, a.mode)
        assertEquals(1740L, a.seconds)

        // A new report replaces the local estimate.
        clock.onGameTime(1000, active = true, nowMs = sec(80))
        assertEquals(990L, clock.display(sec(90))!!.seconds)
    }

    @Test
    fun anInactiveGameTimerStandsStill() {
        val clock = SessionClock()
        clock.onGameTime(900, active = false, nowMs = sec(5))
        assertEquals(900L, clock.display(sec(500))!!.seconds)
    }

    @Test
    fun severityFollowsTheTimeLeft() {
        assertEquals(SessionClockSeverity.NORMAL, SessionClock.severity(600))
        assertEquals(SessionClockSeverity.WARN, SessionClock.severity(599))
        assertEquals(SessionClockSeverity.WARN, SessionClock.severity(120))
        assertEquals(SessionClockSeverity.CRITICAL, SessionClock.severity(119))
        assertEquals(SessionClockSeverity.CRITICAL, SessionClock.severity(0))

        val clock = SessionClock()
        clock.onSessionTimer(SessionTimerKind.MAX, 300, sec(0))
        assertEquals(SessionClockSeverity.WARN, clock.display(sec(0))!!.severity)
        assertEquals(SessionClockSeverity.CRITICAL, clock.display(sec(200))!!.severity)
        // The countdown stops at zero.
        assertEquals(0L, clock.display(sec(9_999))!!.seconds)
    }

    @Test
    fun aSessionTimerWithoutSecondsDoesNotChangeTheClock() {
        val clock = SessionClock()
        clock.onSessionTimer(SessionTimerKind.LIMIT, 600, sec(30))
        clock.onSessionTimer(SessionTimerKind.LIMIT, null, sec(35))
        assertEquals(SessionClockMode.REMAINING, clock.display(sec(40))!!.mode)
        assertEquals(590L, clock.display(sec(40))!!.seconds)
    }

    @Test
    fun anIdleWarningShowsItsOwnCountdownThenGivesWayAgain() {
        val clock = SessionClock()
        clock.onSessionTimer(SessionTimerKind.LIMIT, 3000, sec(0))
        clock.onSessionTimer(SessionTimerKind.IDLE, 120, sec(100))

        val idle = clock.display(sec(110))!!
        assertEquals(SessionClockMode.IDLE, idle.mode)
        assertEquals(110L, idle.seconds)

        // Once it ran out the remaining session time is shown again.
        val back = clock.display(sec(230))!!
        assertEquals(SessionClockMode.REMAINING, back.mode)
        assertEquals(2770L, back.seconds)
    }

    @Test
    fun anOldIdleWarningIsDroppedAndNothingShowsWithoutARemainingTime() {
        val clock = SessionClock()
        clock.onSessionTimer(SessionTimerKind.IDLE, 5 * 3600, sec(0))
        assertEquals(SessionClockMode.IDLE, clock.display(sec(60))!!.mode)
        // Once the idle warning is too old there is no elapsed fallback: the clock goes away.
        assertNull(clock.display(SessionClock.IDLE_MAX_AGE_MS + sec(1)))
    }

    @Test
    fun formatsMinutesAndHours() {
        assertEquals("0:00", SessionClock.format(0))
        assertEquals("0:07", SessionClock.format(7))
        assertEquals("12:34", SessionClock.format(12 * 60 + 34))
        assertEquals("59:59", SessionClock.format(3599))
        assertEquals("1:00:00", SessionClock.format(3600))
        assertEquals("2:03:04", SessionClock.format(2 * 3600 + 3 * 60 + 4))
        assertEquals("0:00", SessionClock.format(-4))
    }

    @Test
    fun bannerMinutesRoundUpAndAreNullWithoutSeconds() {
        assertEquals(10, SessionClock.banner(SessionTimerKind.LIMIT, 600)?.minutes)
        assertEquals(10, SessionClock.banner(SessionTimerKind.LIMIT, 541)?.minutes)
        assertEquals(1, SessionClock.banner(SessionTimerKind.MAX, 1)?.minutes)
        assertEquals(1, SessionClock.banner(SessionTimerKind.MAX, 0)?.minutes)
        assertNull(SessionClock.banner(SessionTimerKind.IDLE, null).minutes)
        assertEquals(SessionTimerKind.IDLE, SessionClock.banner(SessionTimerKind.IDLE, 90).kind)
    }
}
