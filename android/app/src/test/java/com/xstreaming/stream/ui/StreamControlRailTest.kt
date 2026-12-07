package com.xstreaming.stream.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController

/** The rail's icons (restored from the RN design): mapping and the controls the icons stand for. */
@RunWith(RobolectricTestRunner::class)
class StreamControlRailTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun closeActivity() {
        controller?.pause()?.stop()?.destroy()
        controller = null
    }

    private fun show(content: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent(content = content)
    }

    private class Recorder : RailActions {
        var position: ScreenPosition? = null
        var mode: StreamInputMode? = null
        var closed = false
        override fun close() { closed = true }
        override fun setInputMode(mode: StreamInputMode) { this.mode = mode }
        override fun editVirtualGamepad() = Unit
        override fun setMouseSensitivity(value: Float) = Unit
        override fun setVibration(enabled: Boolean) = Unit
        override fun setMic(enabled: Boolean) = Unit
        override fun setVolume(value: Float) = Unit
        override fun setShowPerf(enabled: Boolean) = Unit
        override fun setCoverControls(enabled: Boolean) = Unit
        override fun setScreenPosition(position: ScreenPosition) { this.position = position }
        override fun setFsr(enabled: Boolean) = Unit
        override fun selectTab(tab: RailTab) { tabs += tab }
        override fun pressNexus() = Unit
        override fun disconnect() = Unit
        val tabs = mutableListOf<RailTab>()
    }

    private fun state(connected: Boolean = true) = RailState(
        connected = connected,
        isGfn = true,
        inputMode = StreamInputMode.GAMEPAD,
        mouseSensitivity = 1f,
        vibration = true,
        showMic = true,
        micOn = false,
        volume = 0.5f,
        showPerf = false,
        screenPosition = ScreenPosition.CENTER,
        fsr = false,
    )

    @Test
    fun everyScreenPositionHasItsOwnIcon() {
        val icons = ScreenPosition.values().map { railPositionIcon(it) }
        assertEquals(icons.size, icons.toSet().size)
        assertNotEquals(RailIcons.AlignTop, RailIcons.AlignBottom)
    }

    @Test
    fun allIconsBuildFromTheirPathData() {
        // Parsing the hand-copied path strings must not throw, and each is a 24dp glyph.
        listOf(
            RailIcons.InputOff, RailIcons.Gamepad, RailIcons.Mouse, RailIcons.Touch, RailIcons.Vibration,
            RailIcons.VibrationOff, RailIcons.Keyboard, RailIcons.Mic, RailIcons.MicOff, RailIcons.Volume,
            RailIcons.Chart, RailIcons.Image, RailIcons.AlignTop, RailIcons.AlignCenter, RailIcons.AlignBottom,
            RailIcons.AutoFix, RailIcons.Nexus, RailIcons.Power, RailIcons.Close, RailIcons.Edit,
        ).forEach { assertEquals(24f, it.defaultWidth.value, 0f) }
    }

    // One composition per test class run: a second Robolectric activity with Compose hangs here.
    @Test
    fun iconSegmentsButtonsAndCloseWorkAndDisconnectIsAloneBeforeLive() {
        val actions = Recorder()
        var connected by mutableStateOf(true)
        show { StreamControlRail(state(connected), actions, autoFocus = false) }

        // Icon-only segments carry their label as the accessibility description and still click.
        compose.onNodeWithContentDescription("Virtual gamepad").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mouse trackpad").performClick()
        assertEquals(StreamInputMode.MOUSE, actions.mode)

        // The input tab holds the vibration button; Nexus and Disconnect are always in the footer.
        compose.onNodeWithText("Vibration").assertIsDisplayed()
        compose.onNodeWithText("Press Nexus").assertIsDisplayed()
        compose.onNodeWithText("Disconnect").assertIsDisplayed()
        compose.onNodeWithText("Input").assertIsSelected()
        compose.onNodeWithContentDescription("Top").assertDoesNotExist()

        // Audio tab: the microphone and volume, not the input controls; the footer stays.
        compose.onNodeWithText("Audio").performClick()
        compose.onNodeWithText("Audio").assertIsSelected()
        compose.onNodeWithText("Microphone").assertIsDisplayed()
        compose.onNodeWithText("Volume").assertIsDisplayed()
        compose.onNodeWithText("Vibration").assertDoesNotExist()
        compose.onNodeWithText("Press Nexus").assertIsDisplayed()
        compose.onNodeWithText("Disconnect").assertIsDisplayed()

        // Display tab: the screen position segments (icon-only) and the display toggles.
        compose.onNodeWithText("Display").performClick()
        compose.onNodeWithText("Perf stats").assertIsDisplayed()
        compose.onNodeWithContentDescription("Top").performClick()
        assertEquals(ScreenPosition.TOP, actions.position)
        compose.onNodeWithText("Press Nexus").assertIsDisplayed()
        assertEquals(listOf(RailTab.AUDIO, RailTab.DISPLAY), actions.tabs)

        // The close button.
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals(true, actions.closed)

        // Before the stream is live only Disconnect is offered.
        connected = false
        compose.waitForIdle()
        compose.onNodeWithText("Disconnect").assertIsDisplayed()
        compose.onNodeWithText("Vibration").assertDoesNotExist()
        compose.onNodeWithText("Audio").assertDoesNotExist()
    }
}
