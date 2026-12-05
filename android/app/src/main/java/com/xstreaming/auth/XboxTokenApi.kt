package com.xstreaming.auth

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.xstreaming.settings.XalCrypto
import com.xstreaming.settings.XboxAuthClient
import com.xstreaming.settings.parseJsonObjectOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A token endpoint answered with a non-2xx status. */
internal class XboxHttpException(val step: String, val code: Int) : IOException("$step: HTTP $code")

/**
 * The network calls the silent Xbox refresh needs, ported from
 * entities/xbox-token/api/xal.ts (XAL sign-ins) and msal.ts (device-code
 * sign-ins). Interactive sign-in stays in settings/XboxAuthClient.kt and
 * settings/XboxMsalAuthClient.kt; the signed XAL calls are reused from there.
 *
 * An interface so XboxTokenPipeline can be tested without a network.
 */
internal interface XboxTokenApi {
    /** xal.ts refreshUserToken(): login.live.com refresh-token grant. */
    suspend fun refreshXalUserToken(refreshToken: String): JsonObject

    /** xal.ts refreshTokens()'s device-token + SISU authorize half, with one ProofKey. */
    suspend fun xalSisuAuthorize(crypto: XalCrypto, userToken: JsonObject): JsonObject

    /** xal.ts doXstsAuthorization(): signed XSTS authorize from the SISU UserToken. */
    suspend fun xalXsts(crypto: XalCrypto, sisuUserToken: String, relyingParty: String): XstsToken

    /** msal.ts refreshUserToken(): Microsoft identity platform refresh-token grant. */
    suspend fun refreshMsalUserToken(refreshToken: String, forceIp: String): JsonObject

    /** msal.ts doXstsAuthentication(): RPS user token -> Xbox Live user token. */
    suspend fun msalUserAuthenticate(accessToken: String, forceIp: String): XstsToken

    /** msal.ts doXstsAuthorization(): unsigned XSTS authorize. */
    suspend fun msalXsts(userToken: String, relyingParty: String, forceIp: String): XstsToken

    /** xal.ts / msal.ts getStreamToken(): gssv /v2/login/user for one offering. */
    suspend fun gssvLogin(gssvToken: String, offering: String, forceIp: String): JsonObject

    /** profile.ts fetchXboxProfile(): Gamertag and AccountTier settings, null on any failure. */
    suspend fun fetchProfile(webToken: XstsToken): XboxProfile?
}

internal class OkHttpXboxTokenApi(private val client: OkHttpClient) : XboxTokenApi {

    private companion object {
        // xal.ts's _app.AppId and msal.ts's _clientId.
        const val XAL_APP_ID = "000000004c20a908"
        const val MSAL_CLIENT_ID = "1f907974-e22b-4810-a9de-d9647380c97e"
        const val XAL_SCOPE = "service::user.auth.xboxlive.com::MBI_SSL"
        const val MSAL_SCOPE = "xboxlive.signin openid profile offline_access"

        const val LIVE_TOKEN_URL = "https://login.live.com/oauth20_token.srf"
        const val MSAL_TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
        const val USER_AUTHENTICATE_URL = "https://user.auth.xboxlive.com/user/authenticate"
        const val XSTS_AUTHORIZE_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
        const val PROFILE_URL = "https://profile.xboxlive.com/users/me/profile/settings?settings=Gamertag,AccountTier"

        const val NO_CACHE = "no-store, must-revalidate, no-cache"
        const val BROWSER_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"

        // xal.ts's getDeviceTokenHack() retries a 400 forever; three tries is
        // enough for the transient failure it works around.
        const val DEVICE_TOKEN_ATTEMPTS = 3

        val JSON = "application/json".toMediaType()
    }

    override suspend fun refreshXalUserToken(refreshToken: String): JsonObject {
        val form = FormBody.Builder()
            .add("client_id", XAL_APP_ID)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("scope", XAL_SCOPE)
            .build()
        val request = Request.Builder()
            .url(LIVE_TOKEN_URL)
            .header("Cache-Control", NO_CACHE)
            .post(form)
            .build()
        return executeJson("XAL token refresh", request)
    }

    override suspend fun xalSisuAuthorize(crypto: XalCrypto, userToken: JsonObject): JsonObject {
        var deviceToken: JsonObject? = null
        var lastError: Exception? = null
        for (attempt in 1..DEVICE_TOKEN_ATTEMPTS) {
            try {
                deviceToken = XboxAuthClient.getDeviceToken(crypto)
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        val token = deviceToken ?: throw IOException("device token: ${lastError?.message}", lastError)
        return XboxAuthClient.doSisuAuthorize(crypto, userToken, token, null)
    }

    override suspend fun xalXsts(crypto: XalCrypto, sisuUserToken: String, relyingParty: String): XstsToken =
        XstsToken(XboxAuthClient.doXstsAuthorization(crypto, sisuUserToken, relyingParty))

    override suspend fun refreshMsalUserToken(refreshToken: String, forceIp: String): JsonObject {
        val form = FormBody.Builder()
            .add("client_id", MSAL_CLIENT_ID)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("scope", MSAL_SCOPE)
            .build()
        val request = Request.Builder()
            .url(MSAL_TOKEN_URL)
            .header("Cache-Control", NO_CACHE)
            .forwardedFor(forceIp)
            .post(form)
            .build()
        return executeJson("MSAL token refresh", request)
    }

    override suspend fun msalUserAuthenticate(accessToken: String, forceIp: String): XstsToken {
        val payload = JsonObject().apply {
            add("Properties", JsonObject().apply {
                addProperty("AuthMethod", "RPS")
                addProperty("RpsTicket", "d=$accessToken")
                addProperty("SiteName", "user.auth.xboxlive.com")
            })
            addProperty("RelyingParty", "http://auth.xboxlive.com")
            addProperty("TokenType", "JWT")
        }
        val request = Request.Builder()
            .url(USER_AUTHENTICATE_URL)
            .header("x-xbl-contract-version", "1")
            .header("Cache-Control", "no-cache")
            .header("Origin", "https://www.xbox.com")
            .header("Referer", "https://www.xbox.com/")
            .forwardedFor(forceIp)
            .post(payload.toString().toRequestBody(JSON))
            .build()
        return XstsToken(executeJson("user authenticate", request))
    }

    override suspend fun msalXsts(userToken: String, relyingParty: String, forceIp: String): XstsToken {
        val payload = JsonObject().apply {
            add("Properties", JsonObject().apply {
                addProperty("SandboxId", "RETAIL")
                add("UserTokens", JsonArray().apply { add(userToken) })
            })
            addProperty("RelyingParty", relyingParty)
            addProperty("TokenType", "JWT")
        }
        val request = Request.Builder()
            .url(XSTS_AUTHORIZE_URL)
            .header("x-xbl-contract-version", "1")
            .header("Cache-Control", "no-cache")
            .header("Origin", "https://www.xbox.com")
            .header("Referer", "https://www.xbox.com/")
            .header("Accept", "*/*")
            .header("ms-cv", "0")
            .header("User-Agent", BROWSER_UA)
            .forwardedFor(forceIp)
            .post(payload.toString().toRequestBody(JSON))
            .build()
        return XstsToken(executeJson("XSTS authorize", request))
    }

    override suspend fun gssvLogin(gssvToken: String, offering: String, forceIp: String): JsonObject {
        val payload = JsonObject().apply {
            addProperty("token", gssvToken)
            addProperty("offeringId", offering)
        }
        val request = Request.Builder()
            .url("https://$offering.gssv-play-prod.xboxlive.com/v2/login/user")
            .header("Cache-Control", NO_CACHE)
            .header("x-gssv-client", "XboxComBrowser")
            .forwardedFor(forceIp)
            .post(payload.toString().toRequestBody(JSON))
            .build()
        return executeJson("gssv login ($offering)", request)
    }

    override suspend fun fetchProfile(webToken: XstsToken): XboxProfile? {
        val token = webToken.token ?: return null
        val uhs = webToken.userHash ?: return null
        val request = Request.Builder()
            .url(PROFILE_URL)
            .header("Authorization", "XBL3.0 x=$uhs;$token")
            .header("x-xbl-contract-version", "3")
            .header("Accept", "application/json")
            .get()
            .build()
        return try {
            parseXboxProfile(executeJson("profile", request))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun Request.Builder.forwardedFor(forceIp: String): Request.Builder =
        if (forceIp.isNotEmpty()) header("X-Forwarded-For", forceIp) else this

    private suspend fun executeJson(step: String, request: Request): JsonObject {
        val (code, body) = execute(request)
        if (code !in 200..299) throw XboxHttpException(step, code)
        return parseJsonObjectOrNull(body) ?: throw IOException("$step: malformed response")
    }

    // enqueue() + call.cancel() so a cancelled coroutine really aborts the
    // request (same pattern as settings/GfnHttp.kt).
    private suspend fun execute(request: Request): Pair<Int, String> =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use { it.code to (it.body?.string() ?: "") }
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                        return
                    }
                    continuation.resume(result)
                }

                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            })
        }
}
