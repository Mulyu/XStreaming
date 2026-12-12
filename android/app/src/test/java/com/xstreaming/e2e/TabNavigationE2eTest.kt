package com.xstreaming.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TabNavigationE2eTest {
    @get:Rule val e2e = E2eRule()

    @Test
    fun everyTabOpensItsScreen() {
        e2e.network.stubEverything()
        e2e.launchApp()
        // "Recently played" (the sort chip) only exists on the Library screen;
        // waiting on a screen's own text, not a title that other screens also
        // show, keeps a step from passing on the previous screen's content.
        e2e.waitForText("Recently played")
        e2e.waitForText("Stub Racer")
        // A phone refreshes by pulling the list: no refresh button in the header.
        e2e.compose.onNodeWithContentDescription("Refresh").assertDoesNotExist()

        e2e.compose.tab("Store").performClick()
        e2e.compose.tab("Store").assertIsSelected()
        // The Store opens on the wishlist (empty here); turn it off in the filter sheet to browse everything not owned.
        e2e.compose.onNodeWithText("Filter").performClick()
        e2e.compose.onNodeWithText("Wishlist only").performClick()
        e2e.compose.onNode(hasText("Show", substring = true)).performClick()
        e2e.waitForText("Stub Quest")
        e2e.compose.onNodeWithText("Stub Quest").assertIsDisplayed()

        e2e.compose.tab("Charts").performClick()
        e2e.compose.tab("Charts").assertIsSelected()
        // A chart row merges its rank ("#1") and title into one node.
        e2e.waitForText("#1")
        e2e.waitForText("Stub Racer")
        // Provider and filters share one pill row (no separate refresh chip on a phone).
        e2e.compose.onNodeWithText("Xbox").assertIsDisplayed()
        e2e.compose.onNodeWithText("Steam").assertIsDisplayed()
        e2e.compose.onNodeWithText("Best Sellers").assertIsDisplayed()
        e2e.compose.onNodeWithText("Refresh").assertDoesNotExist()

        e2e.compose.tab("Settings").performClick()
        e2e.compose.tab("Settings").assertIsSelected()
        e2e.waitForText("Common")
        // Same header as the other tabs: the tab's title, no back button.
        e2e.compose.onNodeWithText("Xbox").assertIsDisplayed()
        e2e.compose.onNodeWithContentDescription("Navigate back").assertDoesNotExist()

        e2e.compose.tab("Library").performClick()
        e2e.compose.tab("Library").assertIsSelected()
        e2e.waitForText("Recently played")
        e2e.waitForText("Stub Racer")

    }
}
