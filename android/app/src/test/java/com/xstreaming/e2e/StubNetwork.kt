package com.xstreaming.e2e

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The app's whole outside world for e2e tests. Installed as the
 * HttpStubHook interceptor, so it sees every request the shared OkHttp
 * clients make and answers it from the registered routes. A request nobody
 * stubbed is recorded and fails like a dead network; [assertNoUnstubbedRequests]
 * then turns that into a test failure, because the app swallows most network
 * errors and would otherwise let a test pass while talking to the real internet.
 */
class StubNetwork : Interceptor {
    data class Recorded(val method: String, val url: String) {
        override fun toString() = "$method $url"
    }

    private class Route(
        val method: String?,
        val host: String,
        val path: String,
        val prefix: Boolean,
        val status: Int,
        val contentType: String,
        val body: () -> String,
    ) {
        fun matches(request: Request): Boolean {
            if (method != null && !method.equals(request.method, ignoreCase = true)) return false
            val url = request.url
            if (url.host != host) return false
            val actual = url.encodedPath
            return if (prefix) actual.startsWith(path) else actual == path
        }
    }

    // Newest first, so a test can override a default registered earlier.
    private val routes = CopyOnWriteArrayList<Route>()
    private val seen = CopyOnWriteArrayList<Recorded>()
    private val unmatched = CopyOnWriteArrayList<Recorded>()

    /** Every request the app made, in order, stubbed or not. */
    val requests: List<Recorded> get() = seen.toList()

    val unstubbedRequests: List<Recorded> get() = unmatched.toList()

    /** Answers [method] [host][path] (any method when null; any path under [path] when [prefix]). */
    fun stub(
        host: String,
        path: String,
        body: String,
        method: String? = null,
        status: Int = 200,
        prefix: Boolean = false,
        contentType: String = "application/json",
    ) {
        routes.add(0, Route(method, host, path, prefix, status, contentType) { body })
    }

    /** Same as [stub], with the body read from src/test/resources/fixtures/[fixture]. */
    fun stubFixture(
        host: String,
        path: String,
        fixture: String,
        method: String? = null,
        status: Int = 200,
        prefix: Boolean = false,
    ) {
        stub(host, path, Fixtures.text(fixture), method, status, prefix)
    }

    fun assertNoUnstubbedRequests() {
        val bad = unstubbedRequests
        check(bad.isEmpty()) {
            "The app made network requests no test stubbed (stub them with StubNetwork.stub/stubFixture):\n" +
                bad.joinToString("\n") { "  $it" }
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val recorded = Recorded(request.method, request.url.toString())
        seen.add(recorded)
        val route = routes.firstOrNull { it.matches(request) }
        if (route == null) {
            unmatched.add(recorded)
            throw IOException("Unstubbed network request: $recorded")
        }
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(route.status)
            .message("Stub")
            .body(route.body().toResponseBody(route.contentType.toMediaType()))
            .build()
    }
}

object Fixtures {
    fun text(name: String): String {
        val stream = Fixtures::class.java.classLoader!!.getResourceAsStream("fixtures/$name")
            ?: error("Missing test fixture src/test/resources/fixtures/$name")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}
