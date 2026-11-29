package com.xstreaming.settings

import android.content.Context
import android.net.Uri
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class XboxAuthFailed(message: String) : Exception(message)

// Runs [block] on Dispatchers.IO (startSignIn()/finishSignIn() are called
// from a Settings-screen tap, i.e. from rememberCoroutineScope(), whose
// default dispatcher is Main -- every call here does EC keypair generation/
// ECDSA signing (XalCrypto) plus network I/O, neither of which belongs on
// the main thread), and normalizes any failure to XboxAuthFailed so a
// caller only ever needs to catch one exception type -- except
// CancellationException, which must keep propagating (structured
// concurrency), and an XboxAuthFailed thrown deliberately below, which is
// already the right type.
private suspend fun <T> xboxAuthIo(block: suspend () -> T): T = withContext(Dispatchers.IO) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: XboxAuthFailed) {
        throw e
    } catch (e: Exception) {
        // Not just IOException: a malformed/odd response can also surface
        // as some other RuntimeException (e.g. GfnHttp's own body/headers
        // read, or Uri.getQueryParameter() on a non-hierarchical redirect
        // URL in finishSignIn()) -- every failure mode converts to
        // XboxAuthFailed, matching this package's other GFN callers of
        // GfnHttp (GfnTokenRefresh.kt/GfnCloudMatchApi.kt/
        // GfnQueueStatusApi.kt), which all catch this broadly too.
        throw XboxAuthFailed(e.message ?: e.toString())
    }
}

/**
 * Kotlin port of entities/xbox-token/api/xal.ts's interactive sign-in
 * surface: a device token -> SISU authenticate (produces the WebView auth
 * URL) -> [WebView] -> exchange code for a user token -> a fresh device
 * token -> SISU authorize (produces the sisuToken AccountStatus.kt/the
 * still-JS Authentication.ts both read from "user.tokenstore", via
 * XboxTokenStore.kt). Everything past this -- ongoing token refresh, the
 * streaming/web token dance actual game streaming needs -- stays JS's job
 * (Authentication.ts's own startSilentFlow(), via the old RN bridge
 * XalManager): this only needs to land a valid {userToken, sisuToken} pair
 * in MMKV, the same thing an interactive JS sign-in would have produced, so
 * that code can take it from there. No RN bridge for the sign-in itself:
 * XalCrypto.kt (a from-scratch Kotlin port of XalManager.java's own ECDSA
 * signing) does every signed call's Signature header here directly.
 *
 * One XalCrypto instance per sign-in attempt, reused end to end -- its
 * ProofKey has to be the SAME key across every signed call in one attempt,
 * including the two separate device-token fetches below (one for SISU
 * authenticate, a second fresh one for SISU authorize after the WebView
 * round-trip), same as Xal.ts's own getDeviceTokenHack() being called twice
 * through one Xal instance.
 */
object XboxAuthClient {
    // Same app/title id and redirect scheme as Xal.ts's own `_app` --
    // Xbox Live's signature verification and the WebView's redirect
    // interception both depend on these matching exactly.
    private const val APP_ID = "000000004c20a908"
    private const val TITLE_ID = "328178078"
    const val REDIRECT_URI = "ms-xal-000000004c20a908://auth"

    private const val DEVICE_AUTH_URL = "https://device.auth.xboxlive.com/device/authenticate"
    private const val SISU_AUTHENTICATE_URL = "https://sisu.xboxlive.com/authenticate"
    private const val SISU_AUTHORIZE_URL = "https://sisu.xboxlive.com/authorize"
    private const val TOKEN_EXCHANGE_URL = "https://login.live.com/oauth20_token.srf"

    // What the WebView sign-in dialog needs to show the login page and
    // later finish the flow once it captures the redirect.
    data class SignInStart(
        val crypto: XalCrypto,
        val authUrl: String,
        val state: String,
        val codeVerifier: String,
        val sessionId: String?,
    )

    private fun proofKeyJson(crypto: XalCrypto): JsonObject {
        val proofKey = JsonObject()
        proofKey.addProperty("use", "sig")
        proofKey.addProperty("alg", "ES256")
        proofKey.addProperty("kty", "EC")
        proofKey.addProperty("crv", "P-256")
        proofKey.addProperty("x", crypto.keyX)
        proofKey.addProperty("y", crypto.keyY)
        return proofKey
    }

    // Mirrors the Signature/x-xbl-contract-version/Cache-Control headers
    // every XalManager.sign()-using call in xal.ts sends.
    private fun signedRequest(crypto: XalCrypto, url: String, body: JsonObject): Request {
        val bodyText = body.toString()
        val signature = crypto.sign(url, "", bodyText)
        return Request.Builder()
            .url(url)
            .header("x-xbl-contract-version", "1")
            .header("Cache-Control", "no-store, must-revalidate, no-cache")
            .header("Signature", signature)
            .post(bodyText.toRequestBody("application/json".toMediaType()))
            .build()
    }

    // Mirrors getDeviceToken(): a fresh device token, signed with [crypto]'s
    // ProofKey. getDeviceTokenHack()'s retry-on-400 isn't ported -- this
    // whole flow is interactive (started by a Settings tap), so surfacing a
    // rare device-token failure (letting the user tap "sign in" again) is
    // simpler than a silent retry loop.
    private suspend fun getDeviceToken(crypto: XalCrypto): JsonObject {
        val properties = JsonObject()
        properties.addProperty("AuthMethod", "ProofOfPossession")
        properties.addProperty("Id", "{${crypto.nextUuid()}}")
        properties.addProperty("DeviceType", "Android")
        properties.addProperty("SerialNumber", "{${crypto.nextUuid()}}")
        properties.addProperty("Version", "15.0")
        properties.add("ProofKey", proofKeyJson(crypto))

        val payload = JsonObject()
        payload.add("Properties", properties)
        payload.addProperty("RelyingParty", "http://auth.xboxlive.com")
        payload.addProperty("TokenType", "JWT")

        val (code, bodyText) = GfnHttp.execute(signedRequest(crypto, DEVICE_AUTH_URL, payload))
        if (code !in 200..299) {
            throw XboxAuthFailed("device token: HTTP $code")
        }
        return parseJsonObjectOrNull(bodyText) ?: throw XboxAuthFailed("device token: malformed response")
    }

    // Mirrors doSisuAuthentication(): starts the SISU/MSA login, returning
    // the WebView auth URL (MsaOauthRedirect) plus the x-sessionid header
    // doSisuAuthorize() below needs to pass back.
    private suspend fun doSisuAuthenticate(
        crypto: XalCrypto,
        deviceToken: JsonObject,
        codeChallenge: XalCodeChallenge,
        state: String,
    ): Pair<JsonObject, String?> {
        val deviceTokenValue = stringOrNull(deviceToken, "Token")
            ?: throw XboxAuthFailed("device token: missing Token")

        val query = JsonObject()
        query.addProperty("display", "android_phone")
        query.addProperty("code_challenge", codeChallenge.value)
        query.addProperty("code_challenge_method", codeChallenge.method)
        query.addProperty("state", state)

        val payload = JsonObject()
        payload.addProperty("AppId", APP_ID)
        payload.addProperty("TitleId", TITLE_ID)
        payload.addProperty("RedirectUri", REDIRECT_URI)
        payload.addProperty("DeviceToken", deviceTokenValue)
        payload.addProperty("Sandbox", "RETAIL")
        payload.addProperty("TokenType", "code")
        payload.add("Offers", JsonArray().apply { add("service::user.auth.xboxlive.com::MBI_SSL") })
        payload.add("Query", query)

        val (code, bodyText, headers) = GfnHttp.executeWithHeaders(signedRequest(crypto, SISU_AUTHENTICATE_URL, payload))
        if (code !in 200..299) {
            throw XboxAuthFailed("SISU authenticate: HTTP $code")
        }
        val json = parseJsonObjectOrNull(bodyText) ?: throw XboxAuthFailed("SISU authenticate: malformed response")
        return json to headers["x-sessionid"]
    }

    // Starts an interactive sign-in attempt: device token -> SISU
    // authenticate. The caller shows [SignInStart.authUrl] in a WebView and,
    // once it captures the ms-xal-...://auth redirect, calls finishSignIn()
    // with this SAME SignInStart.
    suspend fun startSignIn(): SignInStart = xboxAuthIo {
        val crypto = XalCrypto()
        val deviceToken = getDeviceToken(crypto)
        val codeChallenge = crypto.codeChallenge()
        val state = crypto.randomState()
        val (authenticateResponse, sessionId) = doSisuAuthenticate(crypto, deviceToken, codeChallenge, state)
        val authUrl = stringOrNull(authenticateResponse, "MsaOauthRedirect")
            ?: throw XboxAuthFailed("SISU authenticate: no MsaOauthRedirect")
        SignInStart(crypto, authUrl, state, codeChallenge.verifier, sessionId)
    }

    // Mirrors exchangeCodeForToken(): not signed (XalManager.sign() isn't
    // involved in this call in xal.ts either) -- plain OAuth code exchange.
    private suspend fun exchangeCodeForToken(code: String, codeVerifier: String): JsonObject {
        val form = FormBody.Builder()
            .add("client_id", APP_ID)
            .add("code", code)
            .add("code_verifier", codeVerifier)
            .add("grant_type", "authorization_code")
            .add("redirect_uri", REDIRECT_URI)
            .add("scope", "service::user.auth.xboxlive.com::MBI_SSL")
            .build()
        val request = Request.Builder()
            .url(TOKEN_EXCHANGE_URL)
            .header("Cache-Control", "no-store, must-revalidate, no-cache")
            .post(form)
            .build()
        val (code2, bodyText) = GfnHttp.execute(request)
        if (code2 !in 200..299) {
            throw XboxAuthFailed("token exchange: HTTP $code2")
        }
        return parseJsonObjectOrNull(bodyText) ?: throw XboxAuthFailed("token exchange: malformed response")
    }

    // Mirrors doSisuAuthorization(): exchanges the just-obtained user token
    // (plus a fresh device token, same ProofKey) for the sisuToken that
    // carries the gamertag/membership display claims AccountStatus.kt reads.
    private suspend fun doSisuAuthorize(
        crypto: XalCrypto,
        userToken: JsonObject,
        deviceToken: JsonObject,
        sessionId: String?,
    ): JsonObject {
        val accessToken = stringOrNull(userToken, "access_token")
            ?: throw XboxAuthFailed("user token: missing access_token")
        val deviceTokenValue = stringOrNull(deviceToken, "Token")
            ?: throw XboxAuthFailed("device token: missing Token")

        val payload = JsonObject()
        payload.addProperty("AccessToken", "t=$accessToken")
        payload.addProperty("AppId", APP_ID)
        payload.addProperty("DeviceToken", deviceTokenValue)
        payload.addProperty("Sandbox", "RETAIL")
        payload.addProperty("SiteName", "user.auth.xboxlive.com")
        payload.addProperty("UseModernGamertag", true)
        payload.add("ProofKey", proofKeyJson(crypto))
        if (!sessionId.isNullOrEmpty()) {
            payload.addProperty("SessionId", sessionId)
        }

        val (code, bodyText) = GfnHttp.execute(signedRequest(crypto, SISU_AUTHORIZE_URL, payload))
        if (code !in 200..299) {
            throw XboxAuthFailed("SISU authorize: HTTP $code")
        }
        return parseJsonObjectOrNull(bodyText) ?: throw XboxAuthFailed("SISU authorize: malformed response")
    }

    // Mirrors authenticateUserUsingCode() + refreshTokens()'s own
    // device-token/SISU-authorize half, fused into one call: the WebView
    // captured [redirectUrl], so this finishes the flow and writes the
    // result to MMKV via XboxTokenStore, the same place an interactive JS
    // sign-in would have.
    suspend fun finishSignIn(context: Context, start: SignInStart, redirectUrl: String) = xboxAuthIo {
        val uri = Uri.parse(redirectUrl)
        val error = uri.getQueryParameter("error")
        if (error != null) {
            throw XboxAuthFailed(uri.getQueryParameter("error_description") ?: error)
        }
        val code = uri.getQueryParameter("code") ?: throw XboxAuthFailed("redirect: missing code")
        val returnedState = uri.getQueryParameter("state")
        if (returnedState != start.state) {
            throw XboxAuthFailed("redirect: state mismatch")
        }

        val rawUserToken = exchangeCodeForToken(code, start.codeVerifier)
        val deviceToken = getDeviceToken(start.crypto)
        val rawSisuToken = doSisuAuthorize(start.crypto, rawUserToken, deviceToken, start.sessionId)
        XboxTokenStore.save(context, rawUserToken, rawSisuToken)
    }
}
