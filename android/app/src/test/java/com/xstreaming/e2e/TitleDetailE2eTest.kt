package com.xstreaming.e2e

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The title detail screen on the phone layout, opened from the Library with the store details
 * stubbed: description above the provider list, the screenshot strip, the pinned Play bar and the
 * viewer. (The TV D-pad order is not covered here; it needs a device.)
 */
@RunWith(RobolectricTestRunner::class)
class TitleDetailE2eTest {
    @get:Rule val e2e = E2eRule()

    @Before fun noSlideshowMotion() {
        // The slideshow must not advance on its own with animations off, which also keeps the
        // test clock free of an endless animation.
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun openStubRacerDetail() {
        e2e.network.stubEverything()
        e2e.network.stubTitleDetails()
        e2e.network.stubStoreImages()
        e2e.launchApp()
        // The Library opens on Favorites and the fixture has none: turn the pill off to see the owned titles.
        e2e.showAllLibraryTitles()
        e2e.waitForText("Stub Racer")
        // No remembered provider: a tap on the card opens the detail screen.
        e2e.compose.onNodeWithText("Stub Racer").performClick()
        e2e.waitForText(DESCRIPTION)
    }

    @Test fun descriptionComesBeforeTheProviderList() {
        openStubRacerDetail()

        val description = e2e.compose.onNodeWithText(DESCRIPTION).getBoundsInRoot()
        val playOn = e2e.compose.onNodeWithText("PLAY ON").getBoundsInRoot()
        assertTrue("description ($description) should sit above the provider list ($playOn)", description.top < playOn.top)
    }

    @Test fun showsTheStoreFactsAndPlayBar() {
        openStubRacerDetail()

        e2e.compose.onNodeWithText("Stub Studio").assertExists()
        e2e.compose.onNodeWithText("Stub Publishing").assertExists()
        e2e.compose.onNodeWithText("Single player").assertExists()
        e2e.compose.onNodeWithText("Achievements").assertExists()
        e2e.compose.onNodeWithText("ESRB T").assertExists()
        e2e.compose.onNodeWithTag("detail-hero").assertExists()
        e2e.compose.onNodeWithTag("detail-thumb-0").assertDoesNotExist()
        e2e.compose.onNodeWithTag("detail-play").assertIsDisplayed()
        e2e.compose.onNodeWithText("Other ways to play").assertIsDisplayed()
    }

    @Test fun tappingTheHeroOpensTheViewer() {
        openStubRacerDetail()

        e2e.compose.onNodeWithTag("detail-hero").performClick()
        e2e.waitForText("1 / 3")
        e2e.compose.onNodeWithText("1 / 3").assertExists()
    }

    private companion object {
        const val DESCRIPTION =
            "Stub Racer is a stub racing game. Drift through neon streets, upgrade your car and beat the clock on every track."
    }
}
