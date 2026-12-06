package com.xstreaming.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** GFN account access, backed by settings/GfnTokenRefresh.kt and GfnDeviceAuthClient.kt on device. */
internal interface GfnAccountSource {
    fun state(): GfnAccountState
    suspend fun accessToken(): String?
    suspend fun jwt(): String?
    fun signOut()
}

/** Storage the Xbox sign-out clears that is not plain strings (see AndroidAuthPlatform). */
internal interface XboxSignOutHooks {
    /** membership.ts clearXboxMembership(): an MMKV boolean, so not reachable through KeyValueStore. */
    fun clearMembership()

    /** xcloudCache.ts clearXcloudData(): the cached xCloud catalog (starred titles kept). */
    fun clearXcloudCatalog()
}

/**
 * The real [AuthRepository]. Xbox: reads and refreshes the RN app's token
 * caches (XboxTokenStorage) through XboxTokenPipeline, one refresh at a
 * time. GFN: delegates to the existing native GFN clients.
 */
internal class DefaultAuthRepository(
    private val storage: XboxTokenStorage,
    private val pipeline: XboxTokenPipeline,
    private val settings: () -> AuthSettings,
    private val gfnSource: GfnAccountSource,
    private val signOutHooks: XboxSignOutHooks,
    private val api: XboxTokenApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : AuthRepository {

    private val xboxState = MutableStateFlow<XboxAccountState>(XboxAccountState.Unknown)
    private val gfnState = MutableStateFlow<GfnAccountState>(GfnAccountState.Unknown)
    override val xbox: StateFlow<XboxAccountState> = xboxState.asStateFlow()
    override val gfn: StateFlow<GfnAccountState> = gfnState.asStateFlow()

    private val xboxMutex = Mutex()

    // Set by invalidateStreamTokens(): the next request skips the cache.
    @Volatile
    private var streamTokensInvalidated = false

    // When xCloud is not offered for the account's region the pipeline
    // returns no xCloud token; remember that briefly so every
    // xcloudStreamToken() call doesn't re-run the whole refresh.
    @Volatile
    private var lastFullRunAt = 0L

    init {
        reload()
    }

    override fun reload() {
        streamTokensInvalidated = false
        lastFullRunAt = 0L
        pipeline.forgetMemory()
        xboxState.value = try {
            xboxStateFromStorage()
        } catch (e: Exception) {
            XboxAccountState.Unknown
        }
        gfnState.value = try {
            gfnSource.state()
        } catch (e: Exception) {
            GfnAccountState.Unknown
        }
    }

    override suspend fun refreshXbox(): Result<Unit> = try {
        ensureXbox(Need.ANY)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun xcloudStreamToken(): StreamToken? = streamToken(Need.CLOUD)

    override suspend fun xhomeStreamToken(): StreamToken? = streamToken(Need.HOME)

    override suspend fun xboxWebToken(): XboxWebToken? {
        val session = ensureXboxOrNull(Need.ANY) ?: return null
        val web = session.web ?: return null
        val token = web.token ?: return null
        val uhs = web.userHash ?: return null
        return XboxWebToken(token, uhs)
    }

    override suspend fun invalidateStreamTokens() {
        streamTokensInvalidated = true
        lastFullRunAt = 0L
    }

    override suspend fun gfnAccessToken(): String? = withContext(io) {
        gfnSource.accessToken().also { refreshGfnState() }
    }

    override suspend fun gfnJwt(): String? = withContext(io) {
        gfnSource.jwt().also { refreshGfnState() }
    }

    override suspend fun signOutXbox() {
        withContext(io) {
            xboxMutex.withLock {
                clearXbox(includeCatalog = true)
            }
        }
    }

    override suspend fun signOutGfn() {
        withContext(io) {
            gfnSource.signOut()
            gfnState.value = GfnAccountState.SignedOut
        }
    }

    private enum class Need { ANY, CLOUD, HOME }

    private data class Session(
        val streaming: CachedStreamingTokens,
        val web: XstsToken?,
    )

    private suspend fun streamToken(need: Need): StreamToken? {
        val session = ensureXboxOrNull(need) ?: return null
        val cached = (if (need == Need.HOME) session.streaming.xHome else session.streaming.xCloud) ?: return null
        val token = cached.gsToken ?: return null
        val regions = cached.regions()
        val s = settings()
        val region = pickRegion(regions, homeName = s.signalingHomeName, cloudName = s.signalingCloudName)
            ?: return null
        return StreamToken(token = token, baseUri = region.baseUri, market = cached.market, regions = regions)
    }

    /** Like [ensureXbox], but null for "signed out" and for a failed refresh. */
    private suspend fun ensureXboxOrNull(need: Need): Session? = try {
        ensureXbox(need)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Returns null when signed out; throws when signed in but the refresh failed. */
    private suspend fun ensureXbox(need: Need): Session? = withContext(io) {
        xboxMutex.withLock {
            val stored = storage.loadTokens()
            if (stored.method == XboxAuthMethod.NONE) {
                xboxState.value = XboxAccountState.SignedOut
                return@withLock null
            }

            val now = clock()
            val cached = storage.loadStreamingTokens()
            val cachedWeb = storage.loadWebToken()
            if (!streamTokensInvalidated && cachedWeb != null && cachedWeb.secondsLeft(now) > 60L &&
                satisfies(cached, need, now)
            ) {
                refreshProfileIfStale(cachedWeb)
                xboxState.value = signedInState(stored, cachedWeb)
                return@withLock Session(cached, cachedWeb)
            }

            val result = try {
                pipeline.run(stored, settings())
            } catch (e: XboxSignInRequired) {
                // Authentication.ts's failure path: tokens are unusable, so
                // forget them and show the account as signed out.
                clearXbox(includeCatalog = false)
                throw e
            }
            streamTokensInvalidated = false
            lastFullRunAt = clock()
            storage.saveStreamingTokens(result.streaming)
            storage.saveWebToken(result.webToken)
            // authSession.ts mirrors the xCloud token's regions for the
            // Settings screen's "Signal server" row.
            result.streaming.xCloud?.regions()?.takeIf { it.isNotEmpty() }?.let {
                storage.saveSignalingCloudRegions(it)
            }
            refreshProfileIfStale(result.webToken)
            xboxState.value = signedInState(result.tokens, result.webToken)
            Session(result.streaming, result.webToken)
        }
    }

    private fun satisfies(cached: CachedStreamingTokens, need: Need, now: Long): Boolean {
        val home = cached.xHome?.isFresh(now) == true
        val cloud = cached.xCloud?.isFresh(now) == true
        return when (need) {
            Need.ANY -> home || cloud
            Need.HOME -> home
            // No xCloud offering for this account: don't re-run the refresh
            // on every call while the xHome token from the last run is fresh.
            Need.CLOUD -> cloud || (home && cached.xCloud == null && now - lastFullRunAt < NO_XCLOUD_RETRY_MS)
        }
    }

    /** profileCache.ts loadXboxProfile(): fetched at most once an hour, kept on failure. */
    private suspend fun refreshProfileIfStale(webToken: XstsToken) {
        val cached = storage.loadProfile()
        val now = clock()
        if (cached != null && now - cached.ts < PROFILE_TTL_MS) return
        val fetched = api.fetchProfile(webToken) ?: return
        // membership.ts treats a missing tier as "no update": keep the last
        // known one rather than letting a lapsed (Silver) account read as active.
        val profile = if (fetched.accountTier == null) {
            fetched.copy(accountTier = cached?.profile?.accountTier)
        } else {
            fetched
        }
        storage.saveProfile(profile, now)
    }

    private fun signedInState(tokens: StoredXboxTokens, webToken: XstsToken?): XboxAccountState.SignedIn {
        val profile = storage.loadProfile()?.profile
        val gamertag = profile?.gamertag?.takeIf { it.isNotEmpty() }
            ?: tokens.sisuGamertag
            ?: webToken?.gamertag
            ?: ""
        return XboxAccountState.SignedIn(
            gamertag = gamertag,
            // The RN app never fed AccountTier to the catalog (its profile
            // fetch had no caller after #502), so membership always counted
            // as active. AccountTier can't tell Game Pass apart anyway: many
            // Game Pass members read 'Silver' since Gold was retired, and
            // that hid their Xbox titles as unowned. xCloud's own
            // hasEntitlement already says what the account can play.
            gamePassActive = true,
        )
    }

    private fun xboxStateFromStorage(): XboxAccountState {
        val stored = storage.loadTokens()
        if (stored.method == XboxAuthMethod.NONE) return XboxAccountState.SignedOut
        return signedInState(stored, storage.loadWebToken())
    }

    private fun refreshGfnState() {
        gfnState.value = try {
            gfnSource.state()
        } catch (e: Exception) {
            gfnState.value
        }
    }

    // tokenstore.clear() + clearStreamToken() + clearWebToken() (which also
    // drops the profile cache and membership flag); a user-initiated
    // sign-out also drops the cached xCloud catalog, like the Settings
    // screen's logout.
    private fun clearXbox(includeCatalog: Boolean) {
        storage.clearTokens()
        storage.clearStreamingTokens()
        storage.clearWebToken()
        storage.clearProfile()
        signOutHooks.clearMembership()
        if (includeCatalog) signOutHooks.clearXcloudCatalog()
        pipeline.forgetMemory()
        streamTokensInvalidated = false
        lastFullRunAt = 0L
        xboxState.value = XboxAccountState.SignedOut
    }

    private companion object {
        const val PROFILE_TTL_MS = 60L * 60 * 1000
        const val NO_XCLOUD_RETRY_MS = 5L * 60 * 1000
    }
}
