package com.xstreaming.core.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import com.xstreaming.stream.ui.RailActions
import com.xstreaming.stream.ui.RailState
import com.xstreaming.stream.ui.ScreenPosition
import com.xstreaming.stream.ui.StreamControlRail
import com.xstreaming.stream.ui.StreamInputMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D-pad Down/Up on the TV screens that scroll, driven through the real focus visuals:
 *  - a LazyColumn (the Chart list): with the old conditional border/scale/zIndex modifiers the next
 *    press crashed in FocusTargetModifierNode.fetchFocusProperties (IllegalStateException);
 *  - a LazyVerticalGrid (the Library): Compose 1.4's own focus search stopped at the last composed
 *    row, so Down never scrolled -- [TvGridFocus] now scrolls a row and carries focus;
 *  - the in-stream control rail: the focused row has to scroll into view.
 *
 * All in ONE composition: with key input, a second Compose test class in the same JVM never gets
 * idle under Robolectric.
 */
@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1000dp-h700dp")
class TvFocusNavigationTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<ComponentActivity>? = null

    @After
    fun closeActivity() {
        scenario?.close()
        scenario = null
    }

    private class Noop : RailActions {
        override fun close() = Unit
        override fun setInputMode(mode: StreamInputMode) = Unit
        override fun editVirtualGamepad() = Unit
        override fun setMouseSensitivity(value: Float) = Unit
        override fun setVibration(enabled: Boolean) = Unit
        override fun setMic(enabled: Boolean) = Unit
        override fun setVolume(value: Float) = Unit
        override fun setShowPerf(enabled: Boolean) = Unit
        override fun setCoverControls(enabled: Boolean) = Unit
        override fun setScreenPosition(position: ScreenPosition) = Unit
        override fun setFsr(enabled: Boolean) = Unit
        override fun pressNexus() = Unit
        override fun disconnect() = Unit
    }

    private fun railState() = RailState(
        connected = true,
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

    private fun press(key: Key, times: Int) {
        repeat(times) {
            compose.onRoot().performKeyInput {
                keyDown(key)
                keyUp(key)
            }
            // The grid scrolls a row and moves focus a frame later.
            compose.waitForIdle()
        }
    }

    @Test
    fun focusFollowsTheRemoteDownAndUpEveryScrollingScreen() {
        val listFirst = FocusRequester()
        val gridFirst = FocusRequester()
        var listFocused = -1
        var listFirstVisible = 0
        var gridFocused = -1
        var gridFirstVisible = 0
        val columns = 3
        val gridCount = 61 // the last row has one item

        scenario = launchComposeContent {
            Row {
                // The Chart: a long LazyColumn of rows wearing every focus style.
                Box(Modifier.width(250.dp).height(300.dp)) {
                    val state = rememberLazyListState()
                    listFirstVisible = state.firstVisibleItemIndex
                    LazyColumn(state = state) {
                        items(60, key = { it }) { i ->
                            val style = when (i % 3) {
                                0 -> Modifier.tvFocusBold()
                                1 -> Modifier.tvFocusRow()
                                else -> Modifier.tvFocusRing()
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(80.dp)
                                    .padding(4.dp)
                                    .then(if (i == 0) Modifier.focusRequester(listFirst) else Modifier)
                                    .onFocusChanged { if (it.isFocused) listFocused = i }
                                    .then(style)
                                    .background(Color.Gray)
                                    .clickable { },
                            )
                        }
                    }
                }
                // The Library: a grid whose last row is a single item.
                Box(Modifier.width(300.dp).height(300.dp)) {
                    val state = rememberLazyGridState()
                    gridFirstVisible = state.firstVisibleItemIndex
                    val nav = rememberTvGridFocus(state, columns, gridCount)
                    LazyVerticalGrid(columns = GridCells.Fixed(columns), state = state) {
                        itemsIndexed((0 until gridCount).toList(), key = { _, it -> it }) { index, _ ->
                            Box(
                                Modifier
                                    .padding(4.dp)
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .then(nav.item(index))
                                    .then(if (index == 0) Modifier.focusRequester(gridFirst) else Modifier)
                                    .onFocusChanged { if (it.isFocused) gridFocused = index }
                                    .tvFocusBold()
                                    .background(Color.Gray)
                                    .clickable { },
                            )
                        }
                    }
                }
                // The in-stream panel, on a short screen.
                Box(Modifier.width(240.dp).height(220.dp)) {
                    StreamControlRail(railState(), Noop(), autoFocus = false)
                }
            }
        }

        // --- Chart list
        compose.runOnIdle { listFirst.requestFocus() }
        press(Key.DirectionDown, 20)
        assertEquals(20, listFocused)
        assertTrue("list did not scroll (firstVisible=$listFirstVisible)", listFirstVisible > 0)

        // --- Library grid
        compose.runOnIdle { gridFirst.requestFocus() }
        press(Key.DirectionDown, 12)
        assertEquals(36, gridFocused) // twelve rows down, same column
        assertTrue("grid did not scroll (firstVisible=$gridFirstVisible)", gridFirstVisible > 0)
        press(Key.DirectionDown, 8)
        assertEquals(60, gridFocused) // the single item of the last row
        press(Key.DirectionUp, 20)
        assertEquals(0, gridFocused)
        assertEquals(0, gridFirstVisible)

        // --- Control rail: the footer is always reachable on a short screen, past the tab's controls
        compose.onNodeWithContentDescription("Virtual gamepad")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        press(Key.DirectionDown, 40)
        compose.onNodeWithText("Disconnect").assertIsDisplayed()

        // --- Control rail tabs: Right flips the tab and keeps focus on the tab row,
        // Down enters the tab's first control, Up returns to the tab.
        compose.onNodeWithText("Input").performSemanticsAction(SemanticsActions.RequestFocus)
        press(Key.DirectionRight, 1)
        compose.onNodeWithText("Audio").assertIsFocused()
        compose.onNodeWithText("Audio").assertIsSelected()
        compose.onNodeWithText("Microphone").assertExists()
        press(Key.DirectionDown, 1)
        compose.onNodeWithText("Microphone").assertIsFocused()
        press(Key.DirectionUp, 1)
        compose.onNodeWithText("Audio").assertIsFocused()
        press(Key.DirectionRight, 1)
        compose.onNodeWithText("Display").assertIsFocused()
        compose.onNodeWithText("Display").assertIsSelected()
        compose.onNodeWithText("Perf stats").assertExists()
        press(Key.DirectionLeft, 2)
        compose.onNodeWithText("Input").assertIsFocused()
        compose.onNodeWithText("Vibration").assertExists()
    }
}
