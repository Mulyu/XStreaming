package com.xstreaming.core.ui

import androidx.compose.ui.Alignment

/**
 * Where the in-stream remaining-time pill sits (Settings > Common > "Remaining time in stream").
 * Stored as a string in the settings JSON (`session_time_position`); pure so it can be tested.
 */
object SessionTimePosition {
    const val OFF = "off"
    const val TOP_END = "top_end"
    const val BOTTOM_END = "bottom_end"
    const val TOP_START = "top_start"
    const val BOTTOM_START = "bottom_start"

    /** The default placement (where the pill always was). */
    const val DEFAULT = TOP_END

    val ALL = listOf(OFF, TOP_END, BOTTOM_END, TOP_START, BOTTOM_START)

    /** [value] when it is one of [ALL], else [DEFAULT] (an unknown or hand-edited value). */
    fun resolve(value: String?): String = if (value != null && value in ALL) value else DEFAULT

    /** The value an older settings blob maps to, from its `show_session_time` boolean. */
    fun fromLegacyShow(show: Boolean): String = if (show) DEFAULT else OFF

    /** Where to draw the pill: the [alignment] and the margins from the screen edges, in dp. */
    data class Placement(
        val alignment: Alignment,
        val topDp: Int,
        val bottomDp: Int,
        val startDp: Int,
        val endDp: Int,
    )

    private const val EDGE_DP = 8
    private const val TOP_DP = 6

    /** Extra top margin so a top corner clears the stats strip when that shows (as before). */
    private const val STATS_TOP_DP = 26

    /** The placement for [value], or null when the clock is off. */
    fun placement(value: String?, statsShown: Boolean): Placement? {
        val top = if (statsShown) STATS_TOP_DP else TOP_DP
        return when (resolve(value)) {
            OFF -> null
            TOP_END -> Placement(Alignment.TopEnd, top, 0, 0, EDGE_DP)
            TOP_START -> Placement(Alignment.TopStart, top, 0, EDGE_DP, 0)
            BOTTOM_END -> Placement(Alignment.BottomEnd, 0, EDGE_DP, 0, EDGE_DP)
            else -> Placement(Alignment.BottomStart, 0, EDGE_DP, EDGE_DP, 0)
        }
    }
}
