package com.xstreaming.stream.xcloud

import java.net.URLEncoder

/** Which sign-in the stored Xbox tokens come from, and its refresh token. */
data class XboxRefreshGrant(val msal: Boolean, val refreshToken: String)

/**
 * The token the session's ReadyToConnect state asks for (`POST /connect
 * {userToken}`): a login.live.com refresh-token grant for the
 * PURPOSE_XBOX_CLOUD_CONSOLE_TRANSFER_TOKEN scope. Port of xal.ts's
 * exchangeRefreshTokenForXcloudTransferToken() and msal.ts's
 * getMsalToken(); the token is the response's "lpt" (XAL client) or
 * access_token (MSAL client).
 *
 * AuthRepository has no call for this yet, so it lives here; it belongs in
 * auth/ once S1 or the cutover moves it.
 */
class XcloudTransferToken(
    private val http: XcloudHttp,
    /** The stored grant, read fresh (the RN app may have refreshed it); null when signed out. */
    private val grant: suspend () -> XboxRefreshGrant?,
    /** settings.force_region_ip, sent as X-Forwarded-For on MSAL sign-ins. */
    private val forceRegionIp: () -> String = { "" },
) {
    suspend fun fetch(): String {
        val stored = grant() ?: throw XcloudSessionException("Sign in to Xbox again", retryable = false)
        val clientId = if (stored.msal) MSAL_CLIENT_ID else XAL_APP_ID
        val form = linkedMapOf(
            "client_id" to clientId,
            "grant_type" to "refresh_token",
            "scope" to SCOPE,
            "refresh_token" to stored.refreshToken,
        )
        if (!stored.msal) {
            // xal.ts sends these empty fields too.
            form["code"] = ""
            form["code_verifier"] = ""
            form["redirect_uri"] = ""
        }
        val headers = linkedMapOf("Content-Type" to "application/x-www-form-urlencoded")
        if (stored.msal) {
            forceRegionIp().takeIf { it.isNotEmpty() }?.let { headers["X-Forwarded-For"] = it }
        } else {
            headers["Cache-Control"] = "no-store, must-revalidate, no-cache"
        }
        val response = http.execute(XcloudHttpRequest("POST", LIVE_TOKEN_URL, headers, encodeForm(form)))
        if (response.code !in 200..299) {
            throw XcloudHttpException("transfer token", response.code, response.body)
        }
        // The Xbox app's (XAL) client gets the token back as "lpt" with no
        // access_token (xal.ts kept res.data and read .lpt); the MSAL client
        // gets access_token (msal.ts copied it into lpt). Accept either.
        val json = parseJson(response.body)?.asObjectOrNull()
        return json?.string("lpt")?.takeIf { it.isNotEmpty() }
            ?: json?.string("access_token")?.takeIf { it.isNotEmpty() }
            ?: throw XcloudSessionException("transfer token: no lpt or access_token")
    }

    companion object {
        // Same ids as auth/XboxTokenApi.kt (xal.ts's _app.AppId, msal.ts's _clientId).
        const val XAL_APP_ID = "000000004c20a908"
        const val MSAL_CLIENT_ID = "1f907974-e22b-4810-a9de-d9647380c97e"
        const val SCOPE = "service::http://Passport.NET/purpose::PURPOSE_XBOX_CLOUD_CONSOLE_TRANSFER_TOKEN"
        const val LIVE_TOKEN_URL = "https://login.live.com/oauth20_token.srf"

        fun encodeForm(form: Map<String, String>): String = form.entries.joinToString("&") { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        }
    }
}
