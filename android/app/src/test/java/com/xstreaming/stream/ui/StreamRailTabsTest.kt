package com.xstreaming.stream.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which controls sit on which rail tab, and when a tab disappears (pure logic, no Compose). */
class StreamRailTabsTest {
    private fun state(
        connected: Boolean = true,
        isGfn: Boolean = true,
        inputMode: StreamInputMode = StreamInputMode.GAMEPAD,
        showMic: Boolean = true,
        coverAvailable: Boolean = false,
    ) = RailState(
        connected = connected,
        isGfn = isGfn,
        inputMode = inputMode,
        mouseSensitivity = 1f,
        vibration = true,
        showMic = showMic,
        micOn = false,
        volume = 0.5f,
        showPerf = false,
        coverAvailable = coverAvailable,
        screenPosition = ScreenPosition.CENTER,
        fsr = false,
    )

    @Test
    fun beforeTheStreamIsLiveThereAreNoTabs() {
        assertEquals(emptyList<RailTab>(), visibleRailTabs(state(connected = false)))
    }

    @Test
    fun aLiveStreamOffersAllThreeTabsInOrder() {
        assertEquals(listOf(RailTab.INPUT, RailTab.AUDIO, RailTab.DISPLAY), visibleRailTabs(state()))
    }

    @Test
    fun inputTabFollowsTheInputModeConditions() {
        assertEquals(
            listOf(RailItem.INPUT_MODE, RailItem.EDIT_PAD, RailItem.VIBRATION),
            railItems(state(inputMode = StreamInputMode.GAMEPAD), RailTab.INPUT),
        )
        assertEquals(
            listOf(RailItem.INPUT_MODE, RailItem.MOUSE_SENSITIVITY, RailItem.VIBRATION),
            railItems(state(inputMode = StreamInputMode.MOUSE), RailTab.INPUT),
        )
        assertEquals(
            listOf(RailItem.INPUT_MODE, RailItem.VIBRATION, RailItem.KEYBOARD),
            railItems(state(inputMode = StreamInputMode.TOUCH), RailTab.INPUT),
        )
        // The mouse slider and the keyboard are GFN-only, as before.
        assertEquals(
            listOf(RailItem.INPUT_MODE, RailItem.VIBRATION),
            railItems(state(isGfn = false, inputMode = StreamInputMode.TOUCH), RailTab.INPUT),
        )
        assertEquals(
            listOf(RailItem.INPUT_MODE, RailItem.VIBRATION),
            railItems(state(isGfn = false, inputMode = StreamInputMode.MOUSE), RailTab.INPUT),
        )
    }

    @Test
    fun audioTabHidesTheMicWhenThereIsNone() {
        assertEquals(listOf(RailItem.MIC, RailItem.VOLUME), railItems(state(showMic = true), RailTab.AUDIO))
        assertEquals(listOf(RailItem.VOLUME), railItems(state(showMic = false), RailTab.AUDIO))
    }

    @Test
    fun displayTabShowsCoverControlsOnlyOnAFoldable() {
        val base = listOf(RailItem.SCREEN_POSITION, RailItem.FSR, RailItem.PERF_STATS)
        assertEquals(base, railItems(state(coverAvailable = false), RailTab.DISPLAY))
        assertEquals(base + RailItem.COVER_CONTROLS, railItems(state(coverAvailable = true), RailTab.DISPLAY))
    }

    @Test
    fun everyLiveTabHasAFirstControlToFocus() {
        visibleRailTabs(state()).forEach { assertTrue(railItems(state(), it).isNotEmpty()) }
    }

    @Test
    fun streamSettingsSitOnTheDisplayTabOnlyWhenThereAreRows() {
        assertTrue(RailItem.STREAM_SETTINGS !in railItems(state(), RailTab.DISPLAY))
        val withRows = state().copy(
            streamSettings = listOf(com.xstreaming.stream.StreamSettingRow(com.xstreaming.stream.StreamSettingId.GFN_FPS, "60 FPS")),
        )
        assertEquals(RailItem.STREAM_SETTINGS, railItems(withRows, RailTab.DISPLAY).last())
    }

    @Test
    fun noControlIsOnTwoTabs() {
        val all = RailTab.values().flatMap { railItems(state(inputMode = StreamInputMode.GAMEPAD, coverAvailable = true), it) }
        assertEquals(all.size, all.toSet().size)
    }
}
