package com.xstreaming.stream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.stream.SessionTimerKind

/** The clock glyph (Material "schedule", 24dp path data; icons-extended is not a dependency). */
private val ClockIcon: ImageVector by lazy {
    ImageVector.Builder("Clock", 14.dp, 14.dp, 24f, 24f).addPath(
        pathData = addPathNodes(
            "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2z" +
                "M12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z" +
                "M12.5,7H11v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z",
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

/**
 * The HUD session clock: a small pill with the elapsed time or, once the service reports a time
 * left, the countdown (amber under 10 minutes, red under 2) with the elapsed time beside it.
 * Text only: it takes no focus and no touches.
 */
@Composable
internal fun StreamSessionClockPill(display: SessionClockDisplay, modifier: Modifier = Modifier) {
    val main = SessionClock.format(display.seconds)
    val label = when (display.mode) {
        SessionClockMode.ELAPSED -> stringResource(R.string.stream_clock_elapsed, main)
        SessionClockMode.REMAINING -> stringResource(R.string.stream_clock_remaining, main)
        SessionClockMode.IDLE -> stringResource(R.string.stream_clock_idle, main)
    }
    val tint = when (display.severity) {
        SessionClockSeverity.CRITICAL -> Palette.danger
        SessionClockSeverity.WARN -> Palette.warning
        SessionClockSeverity.NORMAL -> Palette.white
    }
    Row(
        modifier = modifier
            .background(Palette.black.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(ClockIcon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        Text(
            label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
        if (display.mode != SessionClockMode.ELAPSED) {
            Text(
                stringResource(R.string.stream_clock_elapsed, SessionClock.format(display.elapsedSeconds)),
                color = Palette.textSoft,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

/** A timer warning from GeForce NOW ("About N min left in this session", "Disconnecting soon..."). */
@Composable
internal fun SessionTimerBannerView(banner: SessionTimerBanner, modifier: Modifier = Modifier) {
    val minutes = banner.minutes
    val text = when (banner.kind) {
        SessionTimerKind.LIMIT ->
            if (minutes != null) stringResource(R.string.stream_timer_limit_warning, minutes) else stringResource(R.string.stream_timer_limit_soon)
        SessionTimerKind.MAX ->
            if (minutes != null) stringResource(R.string.stream_timer_max_warning, minutes) else stringResource(R.string.stream_timer_max_soon)
        SessionTimerKind.IDLE ->
            if (minutes != null) stringResource(R.string.stream_timer_idle_warning, minutes) else stringResource(R.string.stream_timer_idle_soon)
    }
    val critical = banner.kind == SessionTimerKind.MAX || (minutes != null && minutes <= 2)
    Text(
        text,
        color = Palette.white,
        fontSize = 14.sp,
        modifier = modifier
            .background(Palette.black.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
            .border(1.dp, (if (critical) Palette.danger else Palette.warning).copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
