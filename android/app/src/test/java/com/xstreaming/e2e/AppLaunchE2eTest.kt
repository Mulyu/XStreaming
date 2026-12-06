package com.xstreaming.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLaunchE2eTest {
    @get:Rule val e2e = E2eRule()

    @Test
    fun launchesToTheLibraryShowingOnlyTheOwnedStubTitle() {
        e2e.network.stubEverything()
        e2e.launchApp()

        e2e.waitForText("Stub Racer")
        // The header counts "shown/loaded": both stub titles are loaded, one is owned.
        e2e.waitForText("1/2")
        e2e.compose.tab("Library").assertIsSelected()
        e2e.compose.onNodeWithText("Stub Racer").assertIsDisplayed()
        // hasEntitlement=false in the fixture: it belongs to the Store tab.
        assertFalse(e2e.compose.hasNodeWithText("Stub Quest"))
    }
}
