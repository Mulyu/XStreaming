package com.xstreaming.stream.ui

import com.xstreaming.stream.SessionTimerKind
import java.util.Locale
import kotlin.math.max

/** What the HUD clock shows. */
enum class SessionClockMode {
    /** Time left, as the service last reported it (cloud gaming time, session limit). */
    REMAINING,

    /** Time until the session is dropped for lack of input. */
    IDLE,
}

enum class SessionClockSeverity { NORMAL, WARN, CRITICAL }

/** One frame of the HUD clock: the countdown value, what it counts down to, and how urgent it is. */
data class SessionClockDisplay(
    val mode: SessionClockMode,
    val seconds: Long,
    val severity: SessionClockSeverity,
)

/** A banner for a service timer warning: [minutes] is rounded up, null when the service gave no seconds. */
data class SessionTimerBanner(val kind: SessionTimerKind, val minutes: Int?)

/**
 * The stream screen's session clock. Once the service reports a time left (xCloud's
 * ShowGameTimeNotification, GeForce NOW's SESSION_LENGTH_TIMER / timerNotification) it counts that
 * down locally from the last report, re-synced by every new report. It shows nothing until a report
 * arrives: there is no elapsed-time display. Pure: the caller passes the clock ([nowMs], any
 * monotonic millisecond clock) so it can be tested.
 */
class SessionClock {
    private data class Report(val secondsLeft: Long, val active: Boolean, val atMs: Long)

    private var remaining: Report? = null
    private var idle: Report? = null

    /** xCloud: cloud gaming time left; the clock is paused while [active] is false. */
    fun onGameTime(secondsLeft: Long, active: Boolean, nowMs: Long) {
        if (secondsLeft < 0) return
        remaining = Report(secondsLeft, active, nowMs)
    }

    /** GeForce NOW: a timer report. A report without seconds only produces the banner. */
    fun onSessionTimer(kind: SessionTimerKind, secondsLeft: Long?, nowMs: Long) {
        if (secondsLeft == null || secondsLeft < 0) return
        val report = Report(secondsLeft, true, nowMs)
        when (kind) {
            SessionTimerKind.IDLE -> idle = report
            SessionTimerKind.LIMIT, SessionTimerKind.MAX -> remaining = report
        }
    }

    private fun left(report: Report, nowMs: Long): Long =
        if (!report.active) report.secondsLeft else max(0L, report.secondsLeft - (nowMs - report.atMs) / 1000L)

    /** What to draw now, or null when the service has not reported a time. */
    fun display(nowMs: Long): SessionClockDisplay? {
        val idleReport = idle
        if (idleReport != null) {
            val left = left(idleReport, nowMs)
            // An idle warning is dropped once it ran out, or when it is old enough that the player
            // surely did something since (the service sends no "cancel").
            if (left > 0 && nowMs - idleReport.atMs <= IDLE_MAX_AGE_MS) {
                return SessionClockDisplay(SessionClockMode.IDLE, left, severity(left))
            }
            idle = null
        }
        val report = remaining ?: return null
        val left = left(report, nowMs)
        return SessionClockDisplay(SessionClockMode.REMAINING, left, severity(left))
    }

    companion object {
        const val WARN_BELOW_SECONDS = 600L
        const val CRITICAL_BELOW_SECONDS = 120L
        const val IDLE_MAX_AGE_MS = 10 * 60 * 1000L

        fun severity(secondsLeft: Long): SessionClockSeverity = when {
            secondsLeft < CRITICAL_BELOW_SECONDS -> SessionClockSeverity.CRITICAL
            secondsLeft < WARN_BELOW_SECONDS -> SessionClockSeverity.WARN
            else -> SessionClockSeverity.NORMAL
        }

        /** "7:05" under an hour, "1:02:03" from an hour on. */
        fun format(seconds: Long): String {
            val total = max(0L, seconds)
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) {
                String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
            } else {
                String.format(Locale.ROOT, "%d:%02d", m, s)
            }
        }

        /** The banner for a warning: whole minutes rounded up (at least 1), null without seconds. */
        fun banner(kind: SessionTimerKind, secondsLeft: Long?): SessionTimerBanner =
            SessionTimerBanner(kind, secondsLeft?.let { max(1L, (it + 59) / 60).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() })
    }
}
