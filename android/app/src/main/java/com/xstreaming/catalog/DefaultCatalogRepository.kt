package com.xstreaming.catalog

import com.xstreaming.auth.AuthRepository
import com.xstreaming.auth.XboxAccountState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The unified catalog the Library and Store screens read: xCloud's entitled
 * titles plus GFN's full catalog with the owned library merged in, built the
 * way useLibraryScreen.ts builds it.
 *
 * - Paints from the MMKV caches first (xCloud titles and the GFN catalog at
 *   any age, the owned library only while fresh), then [refresh] fetches what
 *   is stale: xCloud titles after 6h, the owned library after 6h, the full
 *   catalog after 24h. `force` (pull-to-refresh, Settings) fetches all three.
 * - A source whose fetch fails or comes back empty keeps its previous list;
 *   the state is [CatalogState.Failed] only when every source it tried failed.
 * - Game Pass ownership follows [AuthRepository.xbox] live.
 */
class DefaultCatalogRepository(
    private val auth: AuthRepository,
    private val store: CatalogStore,
    private val remote: CatalogRemote,
    private val scope: CoroutineScope,
    /** App locale ("en", "ja", "zht", ...), from settings. */
    private val appLocale: () -> String,
    /** settings' preferred_game_language, e.g. "ja-JP". */
    private val preferredGameLanguage: () -> String?,
    private val failureMessage: () -> String,
) : CatalogRepository {

    private val mutableState = MutableStateFlow<CatalogState>(CatalogState.Loading)
    override val state: StateFlow<CatalogState> = mutableState.asStateFlow()

    private val refreshLock = Mutex()
    private val fullLock = Mutex()
    private val publishLock = Any()
    private val cacheLoaded = CompletableDeferred<Unit>()

    @Volatile private var xcloudItems: List<Map<String, Any?>> = emptyList()
    @Volatile private var gfnCatalog: List<GfnGame> = emptyList()
    @Volatile private var gfnOwned: List<GfnGame> = emptyList()
    @Volatile private var byKey: Map<String, CatalogTitle> = emptyMap()
    @Volatile private var refreshing = false
    @Volatile private var refreshedOnce = false
    @Volatile private var lastFailed = false
    @Volatile private var fullLoading = false
    @Volatile private var listOutcomes: List<Outcome> = emptyList()
    @Volatile private var fullOutcome: Outcome? = null

    init {
        scope.launch {
            try {
                val slug = CatalogLocale.gfnSlug(appLocale())
                xcloudItems = store.xcloudTitles()
                gfnCatalog = GfnGame.fromMaps(store.cachedFullCatalog(slug))
                gfnOwned = GfnGame.fromMaps(store.freshOwnedGames(slug))
            } finally {
                cacheLoaded.complete(Unit)
            }
            publish()
        }
        scope.launch {
            auth.xbox
                .map { xboxActive(it) }
                .distinctUntilChanged()
                .collect {
                    cacheLoaded.await()
                    publish()
                }
        }
    }

    override fun find(key: String): CatalogTitle? = byKey[key]

    override suspend fun refresh(force: Boolean) {
        var gfnToken: String? = null
        refreshLock.withLock {
            cacheLoaded.await()
            refreshing = true
            publish()
            try {
                val slug = CatalogLocale.gfnSlug(appLocale())
                val graphqlLocale = CatalogLocale.gfnGraphqlLocale(appLocale())
                listOutcomes = coroutineScope {
                    // CloudMatch/GraphQL take the GFN JWT (getValidGfnJwt() in the RN app).
                    val token = async { runCatching { auth.gfnJwt() }.getOrNull() }
                    // Each source paints as soon as it lands, like the RN
                    // screen's independent setState calls: xCloud must not
                    // wait on GFN (and vice versa).
                    val xcloud = async { refreshXcloud(force).also { publish() } }
                    val owned = async { refreshOwned(force, slug, graphqlLocale) { token.await() }.also { publish() } }
                    val result = listOf(xcloud.await(), owned.await())
                    gfnToken = token.await()
                    result
                }
                // With a GFN token the full catalog is tried next; judge
                // "every source failed" once it lands so a failed xCloud
                // doesn't flash an error before GFN's list arrives.
                if (gfnToken == null) {
                    fullOutcome = null
                    lastFailed = failed()
                }
            } finally {
                refreshing = false
                refreshedOnce = true
                publish()
            }
        }
        refreshFullCatalogInBackground(force) { gfnToken }
    }

    /**
     * GFN's full catalog is up to 40 sequential pages, so like the RN
     * screen's loadGfnFullCatalog it stays out of [refreshing]: the spinner
     * and the xCloud/owned lists don't wait for it, and it paints whenever it
     * lands. A refresh while one is already running doesn't start another.
     */
    private suspend fun refreshFullCatalogInBackground(force: Boolean, token: suspend () -> String?) {
        if (!fullLock.tryLock()) return
        try {
            fullLoading = true
            publish()
            val slug = CatalogLocale.gfnSlug(appLocale())
            val graphqlLocale = CatalogLocale.gfnGraphqlLocale(appLocale())
            fullOutcome = try {
                refreshFullCatalog(force, slug, graphqlLocale, token)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.xstreaming.core.diag.Diagnostics.logError("catalog full refresh", e)
                Outcome.FAILED
            }
            lastFailed = failed()
        } finally {
            fullLoading = false
            fullLock.unlock()
            publish()
        }
    }

    private fun failed(): Boolean {
        val tried = (listOutcomes + listOfNotNull(fullOutcome)).filter { it != Outcome.SKIPPED }
        return tried.isNotEmpty() && tried.all { it == Outcome.FAILED }
    }

    private suspend fun refreshXcloud(force: Boolean): Outcome {
        if (!force && store.isXcloudTitlesFresh()) return Outcome.SKIPPED
        val token = runCatching { auth.xcloudStreamToken() }.getOrNull() ?: return Outcome.SKIPPED
        val load = remote.xcloudTitles(
            host = token.baseUri,
            gsToken = token.token,
            lang = CatalogLocale.xcloudLang(preferredGameLanguage()),
        )
        val (status, entitled, hydrated) = when (load) {
            XcloudLoad.Failed -> Triple(XcloudCatalogStatus.State.FAILED, 0, 0)
            XcloudLoad.Empty -> Triple(XcloudCatalogStatus.State.EMPTY, 0, 0)
            is XcloudLoad.Loaded -> Triple(XcloudCatalogStatus.State.LOADED, load.entitledCount, load.titles.size)
        }
        store.saveXcloudStatus(XcloudCatalogStatus(System.currentTimeMillis(), status, entitled, hydrated))
        if (load is XcloudLoad.Loaded && load.titles.isNotEmpty()) {
            store.saveXcloudTitles(load.titles)
            xcloudItems = load.titles
        }
        return if (load == XcloudLoad.Failed) Outcome.FAILED else Outcome.UPDATED
    }

    private suspend fun refreshOwned(
        force: Boolean,
        slug: String,
        graphqlLocale: String,
        token: suspend () -> String?,
    ): Outcome {
        if (!force) {
            val fresh = store.freshOwnedGames(slug)
            if (fresh != null) {
                gfnOwned = GfnGame.fromMaps(fresh)
                return Outcome.SKIPPED
            }
        }
        val jwt = token() ?: return Outcome.SKIPPED
        val result = remote.gfnOwnedGames(jwt, graphqlLocale)
        // Only a complete library is cached, as in fetchGfnOwnedGames.
        if (result.complete) store.saveOwnedGames(slug, result.games)
        if (result.games.isNotEmpty()) gfnOwned = GfnGame.fromMaps(result.games)
        return if (result.complete || result.games.isNotEmpty()) Outcome.UPDATED else Outcome.FAILED
    }

    private suspend fun refreshFullCatalog(
        force: Boolean,
        slug: String,
        graphqlLocale: String,
        token: suspend () -> String?,
    ): Outcome {
        if (!force) {
            val fresh = store.freshFullCatalog(slug)
            if (fresh != null) {
                gfnCatalog = GfnGame.fromMaps(fresh)
                return Outcome.SKIPPED
            }
        }
        val jwt = token() ?: return Outcome.SKIPPED
        val result = remote.gfnFullCatalog(jwt, graphqlLocale)
        store.saveFullCatalogStatus(slug, result.complete, result.games.size, result.totalCount)
        if (result.games.isEmpty()) return Outcome.FAILED
        store.saveFullCatalog(slug, result.games)
        gfnCatalog = GfnGame.fromMaps(result.games)
        return Outcome.UPDATED
    }

    private fun publish() {
        synchronized(publishLock) {
            val titles = buildUnifiedCatalog(
                xcloudItems = xcloudItems,
                gfnGames = mergeOwnedGames(gfnCatalog, gfnOwned),
                xboxActive = xboxActive(auth.xbox.value),
            )
            byKey = titles.associateBy { it.key }
            mutableState.value = when {
                (refreshing || fullLoading) && titles.isEmpty() -> CatalogState.Loading
                refreshing -> CatalogState.Ready(titles, refreshing = true)
                lastFailed -> CatalogState.Failed(failureMessage(), stale = titles)
                titles.isEmpty() && !refreshedOnce -> CatalogState.Loading
                else -> CatalogState.Ready(titles)
            }
        }
    }

    private enum class Outcome { SKIPPED, UPDATED, FAILED }

    private companion object {
        /** Unknown or signed out counts as active, as `xboxActive` left out does in JS. */
        fun xboxActive(state: XboxAccountState): Boolean =
            (state as? XboxAccountState.SignedIn)?.gamePassActive ?: true
    }
}
