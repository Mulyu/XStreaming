package com.xstreaming.e2e

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.gson.JsonParser
import com.xstreaming.settings.defaultSettings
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
}
