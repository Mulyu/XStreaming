package com.xstreaming.core.ui

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Window
import kotlin.math.abs

/**
 * The display's refresh rate, for streams above 60 fps: a 120 fps stream only looks smooth on a
 * panel that runs at 120 Hz (or a multiple of it), and Android keeps an app at 60 Hz unless it
 * asks. The decisions are pure ([pick], [needsHigherRefreshNote]); the rest reads the display and
 * sets the window's preferred refresh rate.
 */
object DisplayRefresh {
    /** A stream above this many fps asks the display for a matching refresh rate. */
    const val HINT_ABOVE_FPS = 60

    /** Below this many Hz the display is no good for a 120 fps stream (90 Hz is the lowest "high" mode). */
    const val ENOUGH_FOR_120_HZ = 100f

    private const val TOLERANCE = 0.5f

    /**
     * The refresh rate to prefer for a stream of [streamFps], out of the display's [supportedRates],
     * or null for no preference (a 60 fps stream, or a display that has nothing above 60 Hz).
     * An exact multiple of the stream rate comes first (the smallest one; every frame then shows
     * the same number of refreshes), else the highest rate the display has.
     */
    fun pick(streamFps: Float, supportedRates: List<Float>): Float? {
        if (streamFps <= HINT_ABOVE_FPS) return null
        val rates = supportedRates.filter { it > HINT_ABOVE_FPS }.distinct().sorted()
        if (rates.isEmpty()) return null
        val multiple = rates.firstOrNull { rate ->
            val times = Math.round(rate / streamFps)
            times >= 1 && abs(rate - times * streamFps) <= TOLERANCE
        }
        return multiple ?: rates.last()
    }

    /** True when the display cannot do about 120 Hz, so the 120 fps choice deserves a note. */
    fun needsHigherRefreshNote(maxRefreshRate: Float): Boolean = maxRefreshRate < ENOUGH_FOR_120_HZ

    /** The refresh rates of the default display's modes (empty if they cannot be read). */
    fun supportedRates(context: Context): List<Float> = try {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        display?.supportedModes?.map { it.refreshRate }?.distinct()?.sorted().orEmpty()
    } catch (e: Exception) {
        emptyList()
    }

    /** The highest refresh rate the display supports, 60 when unknown. */
    fun maxRefreshRate(context: Context): Float {
        val rates = supportedRates(context)
        return rates.maxOrNull() ?: 60f
    }

    /**
     * Asks for the refresh rate that suits a [streamFps] stream; false when there was nothing to ask
     * for. [reset] undoes it.
     */
    fun apply(window: Window, context: Context, streamFps: Float): Boolean {
        val rate = pick(streamFps, supportedRates(context)) ?: return false
        return try {
            window.attributes = window.attributes.apply { preferredRefreshRate = rate }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Back to the system's choice. */
    fun reset(window: Window) {
        try {
            if (window.attributes.preferredRefreshRate != 0f) {
                window.attributes = window.attributes.apply { preferredRefreshRate = 0f }
            }
        } catch (e: Exception) {
        }
    }
}
