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
data class StreamToken(val token: String, val baseUri: String)
