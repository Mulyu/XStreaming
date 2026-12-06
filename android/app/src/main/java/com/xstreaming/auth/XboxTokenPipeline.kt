package com.xstreaming.auth

import com.xstreaming.settings.XalCrypto
import kotlinx.coroutines.CancellationException

/** The Settings values the token calls read (shared/lib/settings.ts). */
internal data class AuthSettings(
    val forceRegionIp: String,
    val signalingCloudName: String,
    val signalingHomeName: String,
)

/** The refresh token was refused: the user has to sign in again. */
internal class XboxSignInRequired(message: String, cause: Throwable? = null) : Exception(message, cause)

internal data class XboxSessionTokens(
    val tokens: StoredXboxTokens,
    val streaming: CachedStreamingTokens,
    val webToken: XstsToken,
)

/**
 * Authentication.ts / MsalAuthentication.ts's silent flow, minus the UI
 * callbacks: from the stored user token to fresh streaming tokens (xHome,
 * xCloud) and the xboxlive.com web token.
 *
 * Differences from the RN flow, all on the safe side:
 * - A failure only signs the user out when the account itself is refused:
 *   the refresh-token grant answers HTTP 400/401, or XSTS / gssv still
 *   answers 401/403 after the one refresh-and-retry below. The RN flow wiped
 *   the token store on any error, offline included, which is why it had to
 *   skip the check while offline. Network errors, 5xx and 429 keep the
 *   tokens so the next try can succeed.
 * - A 401 from XSTS with a token that was not refreshed this run retries
 *   once after a refresh instead of signing out.
 * - The device-token retry on 400 is bounded (three tries) instead of endless.
 */
internal class XboxTokenPipeline(
    private val api: XboxTokenApi,
    private val storage: XboxTokenStorage,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // xal.ts uses XalManager's one process-wide key; the device token and
    // SISU authorize of one refresh must share it, XSTS accepts any.
    private val crypto by lazy { XalCrypto() }

    // msal.ts keeps its RPS-derived user token in memory only.
    private var msalUserXsts: XstsToken? = null

    fun forgetMemory() {
        msalUserXsts = null
    }

    suspend fun run(stored: StoredXboxTokens, settings: AuthSettings): XboxSessionTokens = try {
        when (stored.method) {
            XboxAuthMethod.XAL -> runXal(stored, settings)
            XboxAuthMethod.MSAL -> runMsal(stored, settings)
            XboxAuthMethod.NONE -> throw XboxSignInRequired("not signed in")
        }
    } catch (e: XboxSignInRequired) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // runXal()/runMsal() already refreshed and retried once on a 401, so
        // a 401/403 that still gets here won't go away by itself: sign out so
        // the app asks for a new sign-in instead of failing on every stream.
        if (httpStatus(e) in REJECTED) throw XboxSignInRequired("Xbox account refused: ${e.message}", e)
        throw e
    }

    // XboxHttpException carries the status; XboxAuthClient's signed calls
    // only put it at the end of the message ("XSTS authorize: HTTP 401").
    private fun httpStatus(e: Throwable): Int? {
        (e as? XboxHttpException)?.let { return it.code }
        return e.message?.let { HTTP_STATUS.find(it)?.groupValues?.get(1)?.toIntOrNull() }
    }

    private suspend fun runXal(initial: StoredXboxTokens, settings: AuthSettings): XboxSessionTokens {
        val now = clock()
        // Authentication.ts skips refreshTokens() for 23 hours after the last
        // one; an expired SISU token also needs it.
        val needsRefresh = now - initial.tokenUpdateTime >= REFRESH_AFTER_MS || !initial.sisuValid(now)
        var tokens = if (needsRefresh) refreshXal(initial) else initial
        return try {
            xalSession(tokens, settings)
        } catch (e: XboxHttpException) {
            if (needsRefresh || e.code != 401) throw e
            tokens = refreshXal(tokens)
            xalSession(tokens, settings)
        } catch (e: XboxAuthFailedHttp401) {
            if (needsRefresh) throw e.cause ?: e
            tokens = refreshXal(tokens)
            xalSession(tokens, settings)
        }
    }

    private suspend fun xalSession(tokens: StoredXboxTokens, settings: AuthSettings): XboxSessionTokens {
        val userTokenValue = tokens.sisuUserTokenValue
            ?: throw XboxSignInRequired("SISU token is missing")
        val gssv = xsts401Aware { api.xalXsts(crypto, userTokenValue, GSSV_RELYING_PARTY) }
        val streaming = streamingTokens(gssv, settings)
        val web = xsts401Aware { api.xalXsts(crypto, userTokenValue, WEB_RELYING_PARTY) }
        return XboxSessionTokens(tokens, streaming, web)
    }

    private suspend fun refreshXal(tokens: StoredXboxTokens): StoredXboxTokens {
        val refreshToken = tokens.refreshToken ?: throw XboxSignInRequired("refresh token is missing")
        val userToken = refreshGrant { api.refreshXalUserToken(refreshToken) }
        val sisu = api.xalSisuAuthorize(crypto, userToken)
        return storage.saveTokens(userToken, sisu, clock())
    }

    private suspend fun runMsal(initial: StoredXboxTokens, settings: AuthSettings): XboxSessionTokens {
        val forceIp = settings.forceRegionIp.trim()
        var tokens = initial
        var refreshed = false
        // msal.ts getOrRefreshUserToken(): refresh with a minute or less left.
        if (tokens.userTokenSecondsLeft(clock()) <= 60L) {
            tokens = refreshMsal(tokens, forceIp)
            refreshed = true
        }
        return try {
            msalSession(tokens, settings, forceIp)
        } catch (e: XboxHttpException) {
            if (refreshed || e.code != 401) throw e
            msalUserXsts = null
            tokens = refreshMsal(tokens, forceIp)
            msalSession(tokens, settings, forceIp)
        }
    }

    private suspend fun msalSession(tokens: StoredXboxTokens, settings: AuthSettings, forceIp: String): XboxSessionTokens {
        val userXsts = msalUserXsts?.takeIf { it.secondsLeft(clock()) > 60L && it.token != null }
            ?: run {
                val accessToken = tokens.accessToken ?: throw XboxSignInRequired("access token is missing")
                api.msalUserAuthenticate(accessToken, forceIp).also { msalUserXsts = it }
            }
        val userToken = userXsts.token ?: throw XboxSignInRequired("user token is missing")
        val gssv = api.msalXsts(userToken, GSSV_RELYING_PARTY, forceIp)
        val streaming = streamingTokens(gssv, settings)
        val web = api.msalXsts(userToken, WEB_RELYING_PARTY, forceIp)
        return XboxSessionTokens(tokens, streaming, web)
    }

    private suspend fun refreshMsal(tokens: StoredXboxTokens, forceIp: String): StoredXboxTokens {
        val refreshToken = tokens.refreshToken ?: throw XboxSignInRequired("refresh token is missing")
        val userToken = refreshGrant { api.refreshMsalUserToken(refreshToken, forceIp) }
        // tokenstore.ts save() keeps whatever SISU token it had (none for MSAL).
        return storage.saveTokens(userToken, tokens.sisuToken, clock())
    }

    /**
     * getStreamingToken(): xHome is required; xCloud tries xgpuweb, then the
     * free-to-play offering, and is simply absent where neither is offered.
     */
    private suspend fun streamingTokens(gssv: XstsToken, settings: AuthSettings): CachedStreamingTokens {
        val token = gssv.token ?: throw XboxSignInRequired("gssv XSTS token is missing")
        val forceIp = settings.forceRegionIp.trim()
        val home = CachedStreamingToken(api.gssvLogin(token, "xhome", forceIp), clock())
        val cloud = listOf("xgpuweb", "xgpuwebf2p").firstNotNullOfOrNull { offering ->
            try {
                CachedStreamingToken(api.gssvLogin(token, offering, forceIp), clock())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        return CachedStreamingTokens(xHome = home, xCloud = cloud)
    }

    private inline fun <T> refreshGrant(block: () -> T): T = try {
        block()
    } catch (e: XboxHttpException) {
        if (e.code == 400 || e.code == 401) throw XboxSignInRequired("refresh token refused", e)
        throw e
    }

    // XboxAuthClient's signed XSTS call reports a bad status as
    // XboxAuthFailed("XSTS authorize: HTTP 401"); tag that one case so
    // runXal() can refresh and retry.
    private inline fun <T> xsts401Aware(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e.message?.endsWith("HTTP 401") == true) throw XboxAuthFailedHttp401(e)
        throw e
    }

    private class XboxAuthFailedHttp401(cause: Exception) : Exception(cause.message, cause)

    companion object {
        const val REFRESH_AFTER_MS = 23L * 60 * 60 * 1000
        const val GSSV_RELYING_PARTY = "http://gssv.xboxlive.com/"
        const val WEB_RELYING_PARTY = "http://xboxlive.com"

        private val REJECTED = setOf(401, 403)
        private val HTTP_STATUS = Regex("HTTP (\\d{3})$")
    }
}
