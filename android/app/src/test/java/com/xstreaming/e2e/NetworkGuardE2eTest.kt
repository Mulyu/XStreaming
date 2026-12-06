package com.xstreaming.e2e

import com.xstreaming.core.data.CoreHttp
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** The guarantee the whole tier rests on: nothing reaches the real network. */
@RunWith(RobolectricTestRunner::class)
class NetworkGuardE2eTest {
    @get:Rule val e2e = E2eRule().apply { allowUnstubbedRequests = true }

    @Test
    fun anUnstubbedRequestFailsAndFailsTheTest() {
        val request = Request.Builder().url("https://unstubbed.example.test/api").build()
        try {
            CoreHttp.client.newCall(request).execute()
            fail("an unstubbed request must not reach the network")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Unstubbed network request"))
        }
        assertEquals(listOf("GET https://unstubbed.example.test/api"), e2e.network.unstubbedRequests.map { it.toString() })
        try {
            e2e.network.assertNoUnstubbedRequests()
            fail("assertNoUnstubbedRequests must report it")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("https://unstubbed.example.test/api"))
        }
    }

    @Test
    fun aStubbedRequestIsAnsweredFromTheRoute() {
        e2e.network.stub("api.stub.test", "/hello", """{"ok":true}""", method = "GET")
        val request = Request.Builder().url("https://api.stub.test/hello").build()
        CoreHttp.client.newCall(request).execute().use {
            assertEquals(200, it.code)
            assertEquals("""{"ok":true}""", it.body!!.string())
        }
    }
}
