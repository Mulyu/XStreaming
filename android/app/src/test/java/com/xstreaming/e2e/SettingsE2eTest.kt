package com.xstreaming.e2e

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import com.xstreaming.core.ui.Palette
import androidx.compose.ui.test.performClick
import com.google.gson.JsonParser
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.xstreaming.AudioConfig
import com.xstreaming.core.ui.UiMode
import com.xstreaming.core.ui.isTelevision
import com.xstreaming.settings.defaultSettings
import com.xstreaming.settings.getSettings
import com.xstreaming.settings.resetSettings
import com.xstreaming.settings.saveSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsE2eTest {
    @get:Rule val e2e = E2eRule()

    @Test
    fun changingAChoiceRowIsSavedInTheUserSettingsBlob() {
        e2e.network.stubEverything()
        assertNull(e2e.store.getString("user.settings"))
        e2e.launchApp()
        e2e.waitForText("Stub Racer")

        e2e.compose.tab("Settings").performClick()
        e2e.waitForText("Polling rate")
        e2e.compose.onNodeWithText("Polling rate").performClick()
        e2e.compose.onNodeWithText("250HZ").performClick()

        // Same key and field names the React Native app wrote ("polling_rate"
        // in the "user.settings" JSON); other fields keep their defaults.
        val saved = JsonParser.parseString(e2e.store.getString("user.settings")).asJsonObject
        assertEquals(250.0, saved.get("polling_rate").asDouble, 0.0)
        assertEquals(defaultSettings.resolution, saved.get("resolution").asDouble, 0.0)
    }

    @Test
    fun togglingStereoAudioIsSavedAndAppliedToAudioConfig() {
        e2e.network.stubEverything()
        e2e.launchApp()
        e2e.waitForText("Stub Racer")

        e2e.compose.tab("Settings").performClick()
        e2e.waitForText("Stereo audio")
        e2e.compose.onNodeWithText("Stereo audio").performScrollTo().performClick()
        // The choice dialog's "Enable"; the "Show session time in stream" row (on by default) shows one too.
        e2e.compose.onNode(hasText("Enable") and !hasText("Show session time in stream")).performClick()

        val saved = JsonParser.parseString(e2e.store.getString("user.settings")).asJsonObject
        assertTrue(saved.get("stereo_audio").asBoolean)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertTrue(AudioConfig.isStereoEnabled(context))
    }

    // Regression: after the Scaffold was dropped (#553) nothing set LocalContentColor, so every row
    // title (a Text with no explicit colour) fell back to black on the dark ground.
    @Test
    fun rowTitlesUseTheThemeTextColourNotTheDefaultBlack() {
        e2e.network.stubEverything()
        e2e.launchApp()
        e2e.waitForText("Stub Racer")

        e2e.compose.tab("Settings").performClick()
        e2e.waitForText("Polling rate")
        val layouts = mutableListOf<TextLayoutResult>()
        e2e.compose.onNodeWithText("Polling rate").fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action?.invoke(layouts)
        assertTrue("no text layout for the row title", layouts.isNotEmpty())
        assertEquals(Palette.text, layouts.first().layoutInput.style.color)
    }

    @Test
    fun checkForUpdatesRowReportsTheResult() {
        e2e.network.stubEverything()
        e2e.launchApp()
        e2e.waitForText("Stub Racer")

        e2e.compose.tab("Settings").performClick()
        e2e.waitForText("Check for updates")
        e2e.compose.onNodeWithText("Check for updates").performScrollTo().performClick()
        // The stubbed release feed has no releases.
        e2e.waitForText("You're on the latest version")
    }

    @Test
    fun stereoAudioDefaultsOffAndRoundTrips() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        e2e.store.putString("user.settings", """{"polling_rate":250.0}""")
        val old = getSettings(context)
        assertFalse(old.stereoAudio)
        assertEquals(250.0, old.pollingRate, 0.0)

        saveSettings(context, old.copy(stereoAudio = true))
        assertTrue(getSettings(context).stereoAudio)
        assertTrue(AudioConfig.isStereoEnabled(context))
        resetSettings(context)
        assertFalse(getSettings(context).stereoAudio)
        assertFalse(AudioConfig.isStereoEnabled(context))
    }

    @Test
    fun showSessionTimeDefaultsOnAndRoundTrips() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        e2e.store.putString("user.settings", """{"polling_rate":250.0}""")
        val old = getSettings(context)
        assertTrue(old.showSessionTime)
        assertEquals(250.0, old.pollingRate, 0.0)

        saveSettings(context, old.copy(showSessionTime = false))
        assertFalse(getSettings(context).showSessionTime)
        assertFalse(e2e.store.getString("user.settings")!!.contains("\"show_session_time\":true"))
        resetSettings(context)
        assertTrue(getSettings(context).showSessionTime)
    }

    @Test
    fun uiModeChoiceIsSavedAndDecidesTheLayout() {
        e2e.network.stubEverything()
        e2e.launchApp()
        e2e.waitForText("Stub Racer")

        e2e.compose.tab("Settings").performClick()
        e2e.waitForText("UI mode")
        e2e.compose.onNodeWithText("UI mode").performScrollTo().performClick()
        e2e.compose.onNodeWithText("TV").performClick()

        val saved = JsonParser.parseString(e2e.store.getString("user.settings")).asJsonObject
        assertEquals("tv", saved.get("ui_mode").asString)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // The test device is not a TV; the choice alone makes the app use the TV layout.
        assertTrue(context.isTelevision())
    }

    @Test
    fun uiModeDefaultsToAutoAndFollowsTheStoredChoice() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Settings saved before this option existed.
        e2e.store.putString("user.settings", """{"polling_rate":250.0}""")
        val old = getSettings(context)
        assertEquals("auto", old.uiMode)
        assertEquals(250.0, old.pollingRate, 0.0)
        assertFalse(context.isTelevision()) // auto: this test device is not a TV

        saveSettings(context, old.copy(uiMode = UiMode.TV))
        assertEquals("tv", getSettings(context).uiMode)
        assertTrue(context.isTelevision())
        saveSettings(context, old.copy(uiMode = UiMode.PHONE))
        assertFalse(context.isTelevision())

        // A stored choice is picked up on the next process start.
        saveSettings(context, old.copy(uiMode = UiMode.TV))
        UiMode.resetForTest()
        assertTrue(context.isTelevision())

        resetSettings(context)
        assertEquals("auto", getSettings(context).uiMode)
        assertFalse(context.isTelevision())
    }
}
