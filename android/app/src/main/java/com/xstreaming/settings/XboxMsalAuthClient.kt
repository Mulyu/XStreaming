package com.xstreaming.settings

import android.content.Context
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.FormBody
import okhttp3.Request

class XboxMsalAuthFailed(message: String) : Exception(message)
class XboxMsalAuthCancelled : Exception("cancelled")

/**
 * Kotlin port of msal.ts's DeviceCodeResponse -- just the fields
 * XboxMsalSignInDialog needs to show/poll. [forceIp] is resolved once here
 * (not re-read from settings on every poll tick): the device-code request
 * and every poll of it are one continuous attempt against Microsoft's own
 * device_code value, so they need the SAME forwarded IP throughout, even
 * if the user somehow changes force_region_ip mid-poll.
 */
data class XboxMsalDeviceChallenge(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresAt: Long,
    val intervalSeconds: Int,
    val forceIp: String,
)

/**
 * Kotlin port of entities/xbox-token/api/msal.ts's device-code sign-in --
 * the fallback XboxSignInDialog.kt's Failed state offers when the XAL flow
 * (XboxAuthClient.kt) itself fails, same as useXcloudLogin.ts's own
 * startMsal(). Unlike XAL, Microsoft's OAuth device-code grant needs no
 * request signing (XalCrypto) at all -- every call here is plain
 * form-urlencoded over HTTPS, matching msal.ts's doDeviceCodeAuth()/
 * doPollForDeviceCodeAuth() exactly, X-Forwarded-For/force_region_ip
 * included: unlike xal.ts (whose own force_region_ip use is confined to
 * its post-auth streaming-token exchange, not ported here either -- see
 * this object's own doc comment below for why), msal.ts sends that header
 * on every call it makes, this device-code request/poll included, so a
 * user who set force_region_ip specifically to get past a region check on
 * sign-in itself needs it here too.
 *
 * Only the device-code request/poll/token-write is ported here -- not
 * msal.ts's own getStreamingTokens()/getWebToken() (the separate, unsigned
 * XSTS/GSSV dance an actual streaming session needs). Writing a fresh
 * userToken to MMKV and restarting the app (same as
 * XboxAuthClient.finishSignIn()) lets the still-JS Authentication/
 * MsalAuthentication bootstrap (authSession.ts's ensureAuthentication(),
 * which already branches on getAuthenticationMethod() === 'msal') derive
 * those itself on its next silent flow, exactly as an interactive JS MSAL
 * sign-in already would have -- no need to duplicate that whole pipeline
 * natively just for this fallback.
 */
object XboxMsalAuthClient {
    private const val CLIENT_ID = "1f907974-e22b-4810-a9de-d9647380c97e"
    private const val DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
    private const val TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
    private const val SCOPE = "xboxlive.signin openid profile offline_access"

    // msal.ts's own doPollForDeviceCodeAuth() uses the same 900s timeout,
    // but polls at a flat 1s interval and retries on ANY error (even a
    // terminal one like access_denied) until that timeout -- this instead
    // honors the device-code response's own advertised interval and
    // classifies authorization_pending/slow_down/terminal the same way
    // GfnDeviceAuthClient.pollForTokens() already does for GFN's own
    // device-code flow: closer to the OAuth device-flow spec, and avoids
    // hammering Microsoft's token endpoint once a second for up to 15
    // minutes. Purely an internal polling-strategy difference -- this is
    // new native-only UI (XboxMsalSignInDialog), not a stored-data format
    // other code reads, so there's no byte-compatibility reason to keep
    // msal.ts's cruder version.
    private const val POLL_TIMEOUT_MS = 900_000L

    // Mirrors msal.ts's getForceIp() + its own inline `if (forceIp.length >
    // 0) headers['X-Forwarded-For'] = forceIp` on every request it builds.
    private fun formRequest(forceIp: String, url: String, body: FormBody): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .post(body)
        if (forceIp.isNotEmpty()) {
            builder.header("X-Forwarded-For", forceIp)
        }
        return builder.build()
    }

    suspend fun requestDeviceCode(context: Context): XboxMsalDeviceChallenge {
        val forceIp = getSettings(context).forceRegionIp.trim()
        val body = FormBody.Builder()
            .add("client_id", CLIENT_ID)
            .add("scope", SCOPE)
            .build()
        val (code, bodyText) = GfnHttp.execute(formRequest(forceIp, DEVICE_CODE_URL, body))
        val json = parseJsonObjectOrNull(bodyText)
        if (code !in 200..299 || json == null) {
            throw XboxMsalAuthFailed(stringOrNull(json, "error_description") ?: "device code: HTTP $code")
        }
        val deviceCode = stringOrNull(json, "device_code")
            ?: throw XboxMsalAuthFailed("device code: missing device_code")
        val userCode = stringOrNull(json, "user_code")
            ?: throw XboxMsalAuthFailed("device code: missing user_code")
        val verificationUri = stringOrNull(json, "verification_uri")
            ?: throw XboxMsalAuthFailed("device code: missing verification_uri")
        val expiresIn = longOrNull(json, "expires_in") ?: 900L
        val interval = intOrNull(json, "interval") ?: 5
        return XboxMsalDeviceChallenge(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUri = verificationUri,
            expiresAt = System.currentTimeMillis() + expiresIn * 1000,
            intervalSeconds = maxOf(1, interval),
            forceIp = forceIp,
        )
    }

    // Polls until the user completes sign-in on another device, writing the
    // raw token response straight to XboxTokenStore (MSAL shape: userToken
    // only, no sisuToken) as soon as it succeeds. [shouldCancel] is checked
    // both before and after each delay, same as
    // GfnDeviceAuthClient.pollForTokens(), so dismissing the dialog stops
    // this promptly rather than waiting out the current interval first.
    suspend fun pollForToken(context: Context, challenge: XboxMsalDeviceChallenge, shouldCancel: () -> Boolean): JsonObject {
        var intervalMs = challenge.intervalSeconds * 1000L
        val deadline = minOf(challenge.expiresAt, System.currentTimeMillis() + POLL_TIMEOUT_MS)
        while (System.currentTimeMillis() < deadline) {
            if (shouldCancel()) {
                throw XboxMsalAuthCancelled()
            }
            delay(intervalMs)
            if (shouldCancel()) {
                throw XboxMsalAuthCancelled()
            }
            val body = FormBody.Builder()
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .add("client_id", CLIENT_ID)
                .add("device_code", challenge.deviceCode)
                .build()
            // A transient transport failure (connection reset, timeout,
            // DNS hiccup) here is not Microsoft saying anything about this
            // device_code -- keep polling it with the SAME device code
            // until its deadline instead of abandoning an otherwise still
            // live challenge over one dropped request. Catches the same
            // broad Exception (not just IOException) GfnCloudMatchApi's own
            // getWithRetry() already does for this codebase's other
            // retry-wrapped network calls -- a genuine OAuth error response
            // below still ends the poll as appropriate; only CancellationException
            // (structured concurrency) must keep propagating.
            val (code, bodyText) = try {
                GfnHttp.execute(formRequest(challenge.forceIp, TOKEN_URL, body))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            val json = parseJsonObjectOrNull(bodyText)
            if (code in 200..299 && json != null) {
                XboxTokenStore.saveMsalUserToken(context, json)
                return json
            }
            when (stringOrNull(json, "error")) {
                "authorization_pending" -> continue
                "slow_down" -> {
                    intervalMs += 5000
                    continue
                }
                else -> throw XboxMsalAuthFailed(
                    stringOrNull(json, "error_description") ?: stringOrNull(json, "error") ?: "device code poll: HTTP $code",
                )
            }
        }
        throw XboxMsalAuthFailed("expired_token")
    }
}
