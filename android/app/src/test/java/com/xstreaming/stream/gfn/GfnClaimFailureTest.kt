package com.xstreaming.stream.gfn

import com.xstreaming.core.data.InMemoryKeyValueStore
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GfnClaimFailureTest {
    private val errorBody = """{"requestStatus":{"statusCode":3,"statusDescription":"INTERNAL_ERROR_STATUS","unifiedErrorCode":2327101440}}"""

    private fun api(status: Int, calls: MutableList<String>): GfnCloudMatchApi {
        val interceptor = Interceptor { chain ->
            val request = chain.request()
            calls += "${request.method} ${request.url.host}${request.url.encodedPath}"
            Response.Builder()
                .request(request).protocol(Protocol.HTTP_1_1).code(status).message("x")
                .body(errorBody.toResponseBody("application/json".toMediaType()))
                .build()
        }
        return GfnCloudMatchApi(InMemoryKeyValueStore(), { "ja-JP" to "ja_JP" }, OkHttpClient.Builder().addInterceptor(interceptor).build())
    }

    @Test
    fun a500ClaimIsRetriedOnceAndKeepsTheBodyForTheLog() = runBlocking {
        val calls = ArrayList<String>()
        val active = GfnActiveSession("session-1", "100013311", 3, "1.2.3.4", controlIp = "5.6.7.8")
        try {
            api(500, calls).claim(active, "token", GfnStreamSettings(), "client", "device")
            fail("expected a failure")
        } catch (e: GfnCloudMatchException) {
            assertEquals(500, e.httpStatus)
            assertTrue(e.responseBody.contains("INTERNAL_ERROR_STATUS"))
            assertTrue(e.message!!.contains("セッションの再開に失敗しました"))
        }
        // One retry after a 5xx, sent to the session's control address.
        assertEquals(listOf("PUT 5.6.7.8/v2/session/session-1", "PUT 5.6.7.8/v2/session/session-1"), calls)
    }

    @Test
    fun a4xxClaimIsNotRetried() = runBlocking {
        val calls = ArrayList<String>()
        val active = GfnActiveSession("session-1", "100013311", 3, "1.2.3.4")
        try {
            api(400, calls).claim(active, "token", GfnStreamSettings(), "client", "device")
            fail("expected a failure")
        } catch (e: GfnCloudMatchException) {
            assertEquals(400, e.httpStatus)
        }
        assertEquals(listOf("PUT 1.2.3.4/v2/session/session-1"), calls)
    }
}
