package com.xstreaming.auth

import com.google.gson.JsonObject
import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.settings.XalCrypto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class XboxTokenPipelineTest {
    private class MapStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String) = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private class FakeApi(private val xstsError: () -> Exception) : XboxTokenApi {
        var refreshes = 0
        var xstsCalls = 0

        override suspend fun refreshXalUserToken(refreshToken: String): JsonObject = error("unused")
        override suspend fun xalSisuAuthorize(crypto: XalCrypto, userToken: JsonObject): JsonObject = error("unused")
        override suspend fun xalXsts(crypto: XalCrypto, sisuUserToken: String, relyingParty: String): XstsToken =
            error("unused")

        override suspend fun refreshMsalUserToken(refreshToken: String, forceIp: String): JsonObject {
            refreshes++
            return userToken()
        }

        override suspend fun msalUserAuthenticate(accessToken: String, forceIp: String): XstsToken =
            XstsToken(JsonObject().apply { addProperty("Token", "user-xsts") })

        override suspend fun msalXsts(userToken: String, relyingParty: String, forceIp: String): XstsToken {
            xstsCalls++
            throw xstsError()
        }

        override suspend fun gssvLogin(gssvToken: String, offering: String, forceIp: String): JsonObject =
            error("unused")

        override suspend fun fetchProfile(webToken: XstsToken): XboxProfile? = null
    }

    private val now = 1_800_000_000_000L
    private val settings = AuthSettings(forceRegionIp = "", signalingCloudName = "", signalingHomeName = "")

    private fun run(api: FakeApi): Exception {
        val storage = XboxTokenStorage(MapStore())
        val stored = storage.saveTokens(userToken(), null, now)
        return try {
            runBlocking { XboxTokenPipeline(api, storage) { now }.run(stored, settings) }
            fail("expected a failure")
            throw AssertionError()
        } catch (e: Exception) {
            e
        }
    }

    @Test
    fun xstsStillRefusedAfterRefreshNeedsSignIn() {
        val api = FakeApi { XboxHttpException("XSTS authorize", 401) }
        val e = run(api)
        assertTrue(e is XboxSignInRequired)
        assertEquals(1, api.refreshes)
        assertEquals(2, api.xstsCalls)
    }

    @Test
    fun xstsForbiddenNeedsSignIn() {
        assertTrue(run(FakeApi { XboxHttpException("XSTS authorize", 403) }) is XboxSignInRequired)
    }

    @Test
    fun signedXstsMessageStatusIsRead() {
        assertTrue(run(FakeApi { IOException("XSTS authorize: HTTP 403") }) is XboxSignInRequired)
    }

    @Test
    fun serverErrorKeepsTokens() {
        val e = run(FakeApi { XboxHttpException("XSTS authorize", 503) })
        assertTrue(e is XboxHttpException)
    }

    @Test
    fun networkErrorKeepsTokens() {
        val e = run(FakeApi { IOException("timeout") })
        assertTrue(e !is XboxSignInRequired)
    }

    private companion object {
        fun userToken() = JsonObject().apply {
            addProperty("access_token", "access")
            addProperty("refresh_token", "refresh")
            addProperty("expires_in", 3600)
        }
    }
}
