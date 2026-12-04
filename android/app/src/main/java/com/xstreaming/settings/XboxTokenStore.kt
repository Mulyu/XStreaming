package com.xstreaming.settings

import android.content.Context
import com.google.gson.JsonObject
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val XBOX_TOKEN_STORE_KEY = "user.tokenstore"

/**
 * Kotlin port of entities/xbox-token/api/tokenstore.ts's write path.
 * XboxAuthClient.kt (the interactive XAL sign-in this phase adds) is the
 * only native caller for now, but writes through the SAME MMKV key
 * ("user.tokenstore") AccountStatus.kt's getXboxAccountStatus() already
 * reads, and the still-JS Authentication.ts/TokenStore still reads for
 * actual xCloud session streaming -- so a native sign-in has to produce
 * the exact JSON shape tokenstore.ts's own loadJson()/save() would have:
 * {userToken, sisuToken, tokenUpdateTime}, with userToken/sisuToken each
 * the RAW response body passed straight through (TokenData = Record<
 * string, any> on the TS side too -- no field allowlist on either side),
 * not a hand-picked subset.
 */
object XboxTokenStore {
    // Mirrors tokenstore.ts's setUserToken(): normalizes the raw
    // oauth20_token.srf response by adding `expires_on` (an ISO string,
    // computed from `expires_in` relative to now) -- the one field every
    // reader (UserToken.isValid()/getSecondsValid(), tokenstore.ts's own
    // hasValidAuthTokens()) actually checks, since the raw response only
    // carries the relative `expires_in`.
    private fun normalizeUserToken(rawUserToken: JsonObject): JsonObject {
        val expiresIn = longOrNull(rawUserToken, "expires_in") ?: 0L
        val expiresOn = Instant.now().plusSeconds(expiresIn).truncatedTo(ChronoUnit.MILLIS).toString()
        val normalized = rawUserToken.deepCopy()
        normalized.addProperty("expires_on", expiresOn)
        return normalized
    }

    fun save(context: Context, rawUserToken: JsonObject, rawSisuToken: JsonObject) {
        ensureMmkvInitialized(context)
        val payload = JsonObject()
        payload.add("userToken", normalizeUserToken(rawUserToken))
        payload.add("sisuToken", rawSisuToken)
        payload.addProperty("tokenUpdateTime", System.currentTimeMillis())
        NativeSettingsStore.nativeSetMmkvString(XBOX_TOKEN_STORE_KEY, payload.toString())
    }

    // Mirrors tokenstore.ts's own MSAL write path (doPollForDeviceCodeAuth():
    // clear() then setUserToken()+save(), never setSisuToken()): no
    // "sisuToken" key at all, not even null -- tokenstore.ts's save() always
    // JSON.stringifies `sisuToken: this._sisuToken?.data`, and
    // JSON.stringify drops an undefined-valued key entirely, so a plain
    // userToken-only payload here matches that exactly, including
    // discarding any sisuToken a PRIOR XAL sign-in may have left behind
    // (tokenstore.ts's own clear() before setUserToken() does the same).
    // getXboxAccountStatus()/getAuthenticationMethod() both already treat a
    // stored userToken with no sisuToken as "signed in" / 'msal', so this
    // alone is enough for AccountStatus.kt to show the right thing.
    fun saveMsalUserToken(context: Context, rawUserToken: JsonObject) {
        ensureMmkvInitialized(context)
        val payload = JsonObject()
        payload.add("userToken", normalizeUserToken(rawUserToken))
        payload.addProperty("tokenUpdateTime", System.currentTimeMillis())
        NativeSettingsStore.nativeSetMmkvString(XBOX_TOKEN_STORE_KEY, payload.toString())
    }

    // Mirrors tokenstore.ts's clear(). Called on sign-out, alongside
    // SessionCaches.kt's clearStreamToken/clearWebToken/clearXcloudData --
    // same as useSettingsScreen.ts's handleItemPress('logout').
    fun clear(context: Context) {
        ensureMmkvInitialized(context)
        NativeSettingsStore.nativeRemoveMmkvKey(XBOX_TOKEN_STORE_KEY)
    }

    // The stored sisuToken's own UserToken.Token -- what
    // XboxAuthClient.getTokenForRelyingParty() signs a fresh XSTS authorize
    // request with, mirroring xal.ts's getTokenForRelyingParty()/getWebToken()/
    // getStreamingToken() all reading tokenStore.getSisuToken() directly (not
    // re-deriving or validating it first; an expired/invalid one just
    // surfaces as an ordinary HTTP failure from Xbox Live). null when nobody
    // is signed in.
    fun getSisuUserTokenValue(context: Context): String? {
        ensureMmkvInitialized(context)
        val store = parseJsonObjectOrNull(NativeSettingsStore.nativeGetXboxTokenStoreJson())
        val sisuToken = objOrNull(store, "sisuToken")
        val userToken = objOrNull(sisuToken, "UserToken")
        return stringOrNull(userToken, "Token")
    }
}
