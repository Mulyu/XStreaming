package com.xstreaming.e2e

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.xstreaming.app.AppContainer
import com.xstreaming.app.NativeMainActivity
import com.xstreaming.core.data.HttpStubHook
import com.xstreaming.core.data.InMemoryKeyValueStore
import com.xstreaming.core.data.MmkvDefault
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * The e2e environment: in-memory storage ([store], used both by the injected
 * KeyValueStore and by the code that reads MmkvDefault directly), every HTTP
 * request answered by [network], [auth] and [streams] faked, and the app
 * launched through [launchApp] as the real NativeMainActivity.
 *
 * Stub what the first screen loads (usually via [E2eStubs]) BEFORE
 * [launchApp]. Afterwards the container is dropped, and the rule fails the
 * test if the app made any request that was not stubbed, counting the
 * requests that were still in flight when the test body ended (unless
 * [allowUnstubbedRequests]). The container, the stub and the in-memory
 * storage stay installed until the next test replaces them, so background work that
 * outlives a test can neither reach the real network nor read a missing store.
 */
class E2eRule : TestRule {
    val store = InMemoryKeyValueStore()
    val network = StubNetwork()
    val auth = FakeAuthRepository()
    val streams = FakeStreamSessionFactory()

    val compose: ComposeTestRule = createEmptyComposeRule()

    /** For a test that makes unstubbed requests on purpose and checks them itself. */
    var allowUnstubbedRequests = false

    private var scenario: ActivityScenario<NativeMainActivity>? = null

    private val environment = object : ExternalResource() {
        override fun before() {
            MmkvDefault.useBackendForTest(store)
            com.xstreaming.core.ui.UiMode.resetForTest()
            HttpStubHook.stub = network
            AppContainer.installForTest(
                ApplicationProvider.getApplicationContext(),
                AppContainer.Overrides(keyValueStore = store, auth = auth, streams = streams),
            )
        }

        override fun after() {
            scenario?.close()
            scenario = null
            drainBackgroundWork()
            if (!allowUnstubbedRequests) network.assertNoUnstubbedRequests()
        }
    }

    /**
     * The catalog and library loads run in app-scoped coroutines that closing
     * the Activity does not cancel. Give them a moment to finish, so a late
     * request is still seen (and checked) by this test's [network].
     */
    private fun drainBackgroundWork() {
        val quietMillis = 200L
        val deadline = System.nanoTime() + 3_000L * 1_000_000
        var lastCount = -1
        var lastChange = System.nanoTime()
        while (System.nanoTime() < deadline) {
            val count = network.requests.size
            if (count != lastCount) {
                lastCount = count
                lastChange = System.nanoTime()
            } else if (System.nanoTime() - lastChange > quietMillis * 1_000_000) {
                return
            }
            Thread.sleep(20)
        }
    }

    fun launchApp() {
        check(scenario == null) { "launchApp() was already called" }
        scenario = ActivityScenario.launch(NativeMainActivity::class.java)
    }

    /**
     * Waits (real time: the loads run on IO threads) until some node shows
     * [text]. A timeout reports the screen and the requests so far, since
     * "text never appeared" alone says nothing about why.
     */
    /** The Library opens on Favorites and the fixture has none: turn that pill off so the owned titles show. */
    fun showAllLibraryTitles() {
        waitForText("Favorite")
        compose.onNodeWithText("Favorite").performClick()
    }

    fun waitForText(text: String, timeoutMillis: Long = 20_000) {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000
        // waitForIdle (not waitUntil) so results hopping back to the main
        // thread from the IO threads are actually dispatched on every poll.
        while (true) {
            compose.waitForIdle()
            if (compose.hasNodeWithText(text)) return
            if (System.nanoTime() > deadline) break
            Thread.sleep(25)
        }
        throw AssertionError(
            "\"$text\" never appeared within $timeoutMillis ms.\n" +
                "Requests so far:\n" + network.requests.joinToString("\n") { "  $it" } +
                "\nScreen:\n" + compose.onRoot().printToString(100),
        )
    }

    override fun apply(base: Statement, description: Description): Statement =
        RuleChain.outerRule(environment).around(compose).apply(base, description)
}
