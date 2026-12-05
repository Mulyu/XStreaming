package com.xstreaming.auth

import kotlinx.coroutines.flow.StateFlow

/**
 * Contract owned by S1 (auth). Other streams depend only on this file.
 * S1 may add members with default implementations; it must not change or
 * remove existing ones without updating every caller in the same PR.
 *
 * Token storage stays in the MMKV keys the RN app already uses
 * ("user.tokenstore", "gfn.tokens", ...) so a signed-in user stays signed in
 * when prod switches from RN to native.
 */
interface AuthRepository {
    val xbox: StateFlow<XboxAccountState>
    val gfn: StateFlow<GfnAccountState>

    /** Silent refresh at app start and before a stream; never shows UI. */
    suspend fun refreshXbox(): Result<Unit>

    /** xCloud (cloud gaming) streaming token, or null when signed out. */
    suspend fun xcloudStreamToken(): StreamToken?

    /** xHome (console streaming) token, or null when signed out. */
    suspend fun xhomeStreamToken(): StreamToken?

    /** GeForce NOW access token (refreshed if needed), or null when signed out. */
    suspend fun gfnAccessToken(): String?

    suspend fun signOutXbox()
    suspend fun signOutGfn()

    /**
     * The token GFN's CloudMatch API sends as `Authorization: GFNJWT <jwt>`:
     * the OpenID id_token, or the access token when there is none
     * (session.ts's getValidGfnJwt()). Refreshed if needed; null when signed out.
     */
    suspend fun gfnJwt(): String? = gfnAccessToken()

    /**
     * XSTS token for the "http://xboxlive.com" relying party (the RN app's
     * "web token"): what profile, presence and other *.xboxlive.com REST
     * calls authorize with, as `XBL3.0 x=<userHash>;<token>`. Null when
     * signed out.
     */
    suspend fun xboxWebToken(): XboxWebToken? = null

    /**
     * Forget the in-memory freshness of the xCloud/xHome tokens so the next
     * [xcloudStreamToken]/[xhomeStreamToken] fetches new ones. Call it when
     * a session API answers 401 with a token this repository just handed
     * out (xcloudSessionClient.ts's requestWithAuthRetry()).
     */
    suspend fun invalidateStreamTokens() {}

    /**
     * Re-read the signed-in state from storage. Call after an interactive
     * sign-in that wrote the tokens itself (the Settings screen's
     * XboxSignInDialog / XboxMsalSignInDialog / GfnSignInDialog).
     */
    fun reload() {}
}

sealed class XboxAccountState {
    object Unknown : XboxAccountState()
    object SignedOut : XboxAccountState()
    data class SignedIn(
        val gamertag: String,
        /** False when the Game Pass membership lapsed (CatalogOptions.xboxActive). */
        val gamePassActive: Boolean,
    ) : XboxAccountState()
}

sealed class GfnAccountState {
    object Unknown : GfnAccountState()
    object SignedOut : GfnAccountState()
    data class SignedIn(val displayName: String, val membershipTier: String?) : GfnAccountState()
}

/** A streaming service token and the regional base URI it is valid for. */
data class StreamToken(
    val token: String,
    val baseUri: String,
    /** The account's market (e.g. "JP"), from the token response. Catalog and title calls take it. */
    val market: String? = null,
    /** Every region this token can stream from; [baseUri] is the one the user picked or the default. */
    val regions: List<StreamRegion> = emptyList(),
)

/** One entry of a streaming token's offeringSettings.regions. */
data class StreamRegion(val name: String, val baseUri: String, val isDefault: Boolean)

/** An Xbox Live XSTS token and the user hash (uhs) that goes with it. */
data class XboxWebToken(val token: String, val userHash: String) {
    /** The Authorization header value *.xboxlive.com REST APIs expect. */
    val authorizationHeader: String get() = "XBL3.0 x=$userHash;$token"
}
