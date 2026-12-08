package com.xstreaming.chart

import com.xstreaming.app.AppContainer
import com.xstreaming.catalog.CatalogLocale
import com.xstreaming.catalog.CatalogState
import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.XcloudCatalogClient
import com.xstreaming.catalog.isOwned
import com.xstreaming.library.LibraryModule
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class ChartKind { BEST, NEW }

/** What the chart screen draws. */
data class ChartUiState(
    val provider: StoreProvider = StoreProvider.XCLOUD,
    val kind: ChartKind = ChartKind.BEST,
    val saleOnly: Boolean = false,
    /** The current tab's "Available" filter (one per tab). */
    val availableOnly: Boolean = false,
    val rows: List<StoreRow> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
    val favoriteKeys: Set<String> = emptySet(),
    val wishlistKeys: Set<String> = emptySet(),
)

/**
 * The Store screen's state and loading (port of pages/chart/index.tsx's
 * ChartScreen hooks). One per [AppContainer] and kept for the process, the
 * way the RN tab stayed mounted: switching tabs or opening a title keeps the
 * pages scrolled so far.
 *
 * - Xbox: xbox.com's cloud-gaming browse ids, matched to the account's
 *   catalog by product id (or by xCloud title id for another edition);
 *   prices, ratings and genres from the Microsoft Store.
 * - Steam: Steam's own chart, matched to GFN's catalog by Steam app id.
 *
 * All state changes run on the main thread; network calls switch away.
 */
class ChartController internal constructor(
    private val container: AppContainer,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val library = LibraryModule.get(container)
    private val browse = XboxBrowseClient(container.keyValueStore)
    private val steam = SteamChartClient(container.keyValueStore)
    private val priceClient = StorePriceClient()
    private val priceCache = StorePriceCache(container.keyValueStore)

    private val listStates = ChartListStates()

    /** The list's scroll state of one tab and chart; it outlives the screen, so coming back from a title's detail keeps the place. */
    fun listState(provider: StoreProvider, kind: ChartKind): LazyListState = listStates.get(provider, kind)

    private val mutableState = MutableStateFlow(ChartUiState())
    val state: StateFlow<ChartUiState> = mutableState.asStateFlow()

    private var provider = StoreProvider.XCLOUD
    private var kind = ChartKind.BEST
    private var saleOnly = false
    private var xboxAvailableOnly = false
    private var gfnAvailableOnly = false
    private var refreshing = false

    private class Feed {
        var loadedKind: ChartKind? = null
        var generation = 0
        var loading = true
        var loadingMore = false
        var hasMore = true
    }

    private val xbox = Feed()
    private var xboxIds: List<String> = emptyList()
    private var xboxNextCT: String? = null
    private var xboxInline: Map<String, XboxInline> = emptyMap()

    private val gfn = Feed()
    private var steamEntries: List<SteamChartEntry> = emptyList()
    private var steamNextStart = 0

    private var loadMoreInFlight = false

    // What the chart is matched against.
    private var catalogTitles: List<CatalogTitle> = emptyList()
    private var xcloudByProductId: Map<String, CatalogTitle> = emptyMap()
    private var bySteamAppId: Map<String, CatalogTitle> = emptyMap()
    private var xcloudLookup: Map<String, CatalogTitle> = emptyMap()

    // Microsoft Store data, keyed by uppercase product id.
    private var prices: Map<String, PriceInfo> = emptyMap()
    private var ratings: Map<String, RatingInfo> = emptyMap()
    private var genres: Map<String, String> = emptyMap()
    private var basics: Map<String, ProductBasics> = emptyMap()
    private var cloudTitleIds: Map<String, String> = emptyMap()
    private val basicsRequested = HashSet<String>()
    private val cloudRequested = HashSet<String>()
    private var priceSig: String? = null

    private var favoriteKeys: Set<String> = emptySet()
    private var wishlistKeys: Set<String> = emptySet()

    private data class Region(val market: String, val language: String, val xboxLocale: String, val steamCc: String, val steamLanguage: String)

    private fun region(): Region {
        val settings = container.settings.settings.value
        val deviceRegion = Locale.getDefault().country.takeIf { Regex("^[A-Z]{2}$").matches(it) }
        val (market, language) = StorePrice.deriveMarketLanguage(settings.preferredGameLanguage, deviceRegion)
        val lang = language.split('-')[0].ifEmpty { "en" }.lowercase(Locale.ROOT)
        return Region(
            market = market,
            language = language,
            xboxLocale = "$lang-${market.lowercase(Locale.ROOT)}",
            steamCc = market,
            steamLanguage = SteamChartClient.steamLanguageFor(settings.locale),
        )
    }

    init {
        scope.launch {
            container.catalog.state.collect { onCatalog(it) }
        }
        scope.launch {
            library.revision.collect { reloadSaved() }
        }
        library.refreshOnce()
        activate()
    }

    // ---- user actions ----

    fun selectProvider(next: StoreProvider) {
        if (provider == next) return
        provider = next
        activate()
    }

    fun selectKind(next: ChartKind) {
        if (kind == next) return
        kind = next
        activate()
    }

    fun toggleSaleOnly() {
        saleOnly = !saleOnly
        publish()
        maybeContinue()
    }

    fun toggleAvailableOnly() {
        if (provider == StoreProvider.XCLOUD) xboxAvailableOnly = !xboxAvailableOnly else gfnAvailableOnly = !gfnAvailableOnly
        publish()
        if (provider == StoreProvider.XCLOUD) requestXboxExtras()
        maybeContinue()
    }

    /** Re-fetches the current chart's first page without clearing what is shown. */
    fun refresh() {
        if (refreshing) return
        refreshing = true
        publish()
        val feed = feed(provider)
        scope.launch {
            try {
                load(provider, kind, force = true, generation = feed.generation)
            } finally {
                refreshing = false
                publish()
            }
        }
    }

    /** Called when the list nears its end. */
    fun loadMore() {
        val current = provider
        val feed = feed(current)
        if (feed.loading || loadMoreInFlight) return
        if (current == StoreProvider.XCLOUD) {
            if (!feed.hasMore || xboxIds.size >= MAX_CHART_ENTRIES) return
        } else {
            if (!feed.hasMore || steamNextStart >= MAX_CHART_ENTRIES) return
        }
        loadMoreInFlight = true
        feed.loadingMore = true
        publish()
        scope.launch {
            val generation = feed.generation
            try {
                if (current == StoreProvider.XCLOUD) loadMoreXbox(generation) else loadMoreSteam(generation)
            } finally {
                loadMoreInFlight = false
                if (feed.generation == generation) feed.loadingMore = false
                publish()
                maybeContinue()
            }
        }
    }

    /**
     * The catalog title a row stands for: its own match, else the catalog
     * title of the same name (another service or edition), as the RN chart's
     * resolveRowTitle did.
     */
    fun resolve(row: StoreRow): CatalogTitle? =
        row.catalogTitle ?: container.catalog.find(StoreLogic.rowKey(row))

    /** Heart (owned: favorite) or bookmark (not owned: wishlist) on a row. */
    fun toggleSaved(row: StoreRow) {
        val store = library.store
        val key = StoreLogic.rowKey(row)
        if (resolve(row)?.isOwned == true) {
            store.setFavorite(key, !store.isFavorite(key))
        } else if (store.isWishlisted(key)) {
            store.removeFromWishlist(key)
        } else {
            store.addToWishlist(StoreLogic.wishlistEntry(row, provider, System.currentTimeMillis()))
        }
        library.changed()
    }

    /**
     * How a tap on [row] opens: by catalog key when the catalog or the
     * wishlist knows the title (the detail screen reads both), else null and
     * the caller opens the store page.
     */
    fun openKey(row: StoreRow): String? {
        val key = StoreLogic.rowKey(row)
        return key.takeIf { resolve(row) != null || it in wishlistKeys }
    }

    // ---- loading ----

    private fun feed(p: StoreProvider) = if (p == StoreProvider.XCLOUD) xbox else gfn

    /** Loads the current tab's chart unless it already holds the selected kind. */
    private fun activate() {
        val feed = feed(provider)
        if (feed.loadedKind == kind) {
            publish()
            // The extras of a page that finished loading while another tab
            // was on show were skipped (requestXboxExtras checks the tab).
            requestXboxExtras()
            maybeContinue()
            return
        }
        feed.generation++
        feed.loadedKind = kind
        feed.hasMore = true
        feed.loading = true
        // A page request of the old chart may still be running; it clears the
        // flag only for its own generation, so the new chart starts without it.
        feed.loadingMore = false
        if (provider == StoreProvider.XCLOUD) {
            xboxIds = emptyList()
            xboxNextCT = null
        } else {
            steamEntries = emptyList()
            steamNextStart = 0
        }
        publish()
        val p = provider
        val k = kind
        val generation = feed.generation
        scope.launch { load(p, k, force = false, generation = generation) }
    }

    private suspend fun load(p: StoreProvider, k: ChartKind, force: Boolean, generation: Int) {
        val feed = feed(p)
        fun stale() = feed.generation != generation
        val region = region()
        if (p == StoreProvider.XCLOUD) {
            val sort = if (k == ChartKind.BEST) XboxBrowseSort.MOST_POPULAR else XboxBrowseSort.RELEASE_DATE
            val page = (if (force) null else browse.cachedFirstPage(sort, region.xboxLocale))
                ?: run {
                    feed.loading = true
                    publish()
                    browse.fetchPage(sort, region.xboxLocale)
                }
            if (stale()) return
            xboxIds = StoreLogic.dedupeByKey(page.productIds) { it.uppercase(Locale.ROOT) }
            xboxInline = xboxInline + page.inline
            xboxNextCT = page.nextCT
            feed.hasMore = StoreLogic.hasMorePages(page.productIds.size, page.productIds.size, page.totalCount)
            feed.loading = false
            publish()
            requestXboxExtras()
        } else {
            val chart = if (k == ChartKind.BEST) SteamChartKind.TOP_SELLERS else SteamChartKind.NEW
            val cached = if (force) null else steam.cachedFirstPage(chart, region.steamCc)
            if (cached != null) {
                if (stale()) return
                steamEntries = StoreLogic.dedupeByKey(cached) { it.appId }
                // One page-0 response never repeats an app id, so its length is the server offset.
                steamNextStart = cached.size
                feed.hasMore = true
            } else {
                feed.loading = true
                publish()
                val page = steam.fetchPage(chart, region.steamCc, region.steamLanguage, 0)
                if (stale()) return
                steamEntries = StoreLogic.dedupeByKey(page.entries) { it.appId }
                steamNextStart = page.entries.size
                feed.hasMore = StoreLogic.hasMorePages(page.entries.size, page.entries.size, page.totalCount)
            }
            feed.loading = false
            publish()
        }
        maybeContinue()
    }

    /**
     * Fetches pages until one adds a row that is visible under the current
     * filters, the chart ends, or the cap is hit, so every scroll to the end
     * either grows the list or ends paging.
     */
    private suspend fun loadMoreXbox(generation: Int) {
        fun stale() = xbox.generation != generation
        val region = region()
        val sort = if (kind == ChartKind.BEST) XboxBrowseSort.MOST_POPULAR else XboxBrowseSort.RELEASE_DATE
        val seen = xboxIds.mapTo(HashSet()) { it.uppercase(Locale.ROOT) }
        var ct = xboxNextCT
        var count = xboxIds.size
        var more = true
        var found = false
        while (!found && more && count < MAX_CHART_ENTRIES) {
            val page = browse.fetchPage(sort, region.xboxLocale, ct)
            if (stale()) return
            if (page.productIds.isEmpty()) {
                more = false
                break
            }
            count += page.productIds.size
            ct = page.nextCT
            more = StoreLogic.hasMorePages(page.productIds.size, count, page.totalCount) && ct != null
            val newIds = page.productIds.filter { seen.add(it.uppercase(Locale.ROOT)) }
            ensureCloudTitleIds(newIds)
            if (stale()) return
            found = newIds.any(::isVisibleXbox)
            xboxInline = xboxInline + page.inline
            if (newIds.isNotEmpty()) xboxIds = xboxIds + newIds
            xboxNextCT = ct
            publish()
        }
        xbox.hasMore = more && count < MAX_CHART_ENTRIES
        requestXboxExtras()
    }

    private fun isVisibleXbox(id: String): Boolean {
        val key = id.uppercase(Locale.ROOT)
        if (key !in xcloudLookup) return !xboxAvailableOnly
        if (!saleOnly) return true
        return StorePrice.isSaleForDisplay(StorePrice.lookup(prices, id))
    }

    private suspend fun loadMoreSteam(generation: Int) {
        fun stale() = gfn.generation != generation
        val region = region()
        val chart = if (kind == ChartKind.BEST) SteamChartKind.TOP_SELLERS else SteamChartKind.NEW
        val seen = steamEntries.mapTo(HashSet()) { it.appId }
        var start = steamNextStart
        var more = true
        var found = false
        while (!found && more && start < MAX_CHART_ENTRIES) {
            val page = steam.fetchPage(chart, region.steamCc, region.steamLanguage, start)
            if (stale()) return
            if (page.entries.isEmpty()) {
                more = false
                break
            }
            start += page.entries.size
            more = StoreLogic.hasMorePages(page.entries.size, start, page.totalCount)
            val newEntries = page.entries.filter { seen.add(it.appId) }
            found = newEntries.any { entry ->
                (!gfnAvailableOnly || entry.appId in bySteamAppId) && (!saleOnly || entry.originalPrice != null)
            }
            if (newEntries.isNotEmpty()) steamEntries = steamEntries + newEntries
            steamNextStart = start
            publish()
        }
        steamNextStart = start
        gfn.hasMore = more && start < MAX_CHART_ENTRIES
    }

    /**
     * A first page that matches few titles fits on screen with nothing to
     * scroll, so the list's end is never reached: keep loading until enough
     * rows show (or the chart ends). Waits for the catalog when the
     * Available filter needs it.
     */
    private fun maybeContinue() {
        val feed = feed(provider)
        if (feed.loading || feed.loadingMore || !feed.hasMore || loadMoreInFlight) return
        val catalogReady = if (provider == StoreProvider.XCLOUD) {
            !xboxAvailableOnly || xcloudByProductId.isNotEmpty()
        } else {
            !gfnAvailableOnly || bySteamAppId.isNotEmpty()
        }
        if (!catalogReady) return
        if (mutableState.value.rows.size >= MIN_VISIBLE_ROWS) return
        loadMore()
    }

    // ---- catalog and Store data ----

    private fun onCatalog(state: CatalogState) {
        val titles = when (state) {
            is CatalogState.Ready -> state.titles
            is CatalogState.Failed -> state.stale
            CatalogState.Loading -> return
        }
        if (titles === catalogTitles) return
        catalogTitles = titles
        xcloudByProductId = StoreLogic.xcloudByProductId(titles)
        bySteamAppId = StoreLogic.gfnBySteamAppId(titles)
        xcloudLookup = StoreLogic.mergeXcloudLookup(xcloudByProductId, cloudTitleIds)
        publish()
        loadPrices()
        requestXboxExtras()
        maybeContinue()
    }

    /** Prices for the whole entitled catalog up front, through the Library's shared cache. */
    private fun loadPrices() {
        val ids = xcloudByProductId.keys.toList()
        if (ids.isEmpty()) return
        val region = region()
        val sig = "${region.market}:${ids.size}"
        if (sig == priceSig) return
        priceSig = sig
        scope.launch {
            val cache = withContext(Dispatchers.IO) { priceCache.fresh(region.market) }
            if (cache != null) {
                prices = cache.prices + prices
                cache.ratings?.let { ratings = it + ratings }
                cache.genres?.let { genres = it + genres }
                publish()
                if (cache.sig == sig && cache.complete) return@launch
            }
            // The Library asks for the same prices; the sweeper runs one sweep for both and saves it.
            val fetched = library.priceSweeper.sweep(ids, region.market, region.language, sig)
            prices = prices + fetched.prices
            ratings = ratings + fetched.ratings
            genres = genres + fetched.genres
            publish()
            // After a failure a later catalog update asks again (the sweeper fetches only after its cooldown).
            if (!fetched.ok && priceSig == sig) priceSig = null
        }
    }

    /**
     * For chart ids outside the account's catalog: first ask Microsoft's
     * catalog whether another edition the account holds streams them, then
     * (with the Available filter off) fetch name, cover and price to draw them.
     */
    private fun requestXboxExtras() {
        if (provider != StoreProvider.XCLOUD) return
        val ids = xboxIds
        scope.launch {
            ensureCloudTitleIds(ids)
            if (xboxAvailableOnly) return@launch
            val wanted = ids.filter {
                val key = it.uppercase(Locale.ROOT)
                key !in xcloudLookup && basicsRequested.add(key)
            }
            if (wanted.isEmpty()) return@launch
            val region = region()
            val fetched = priceClient.fetch(wanted, region.market, region.language)
            basics = basics + fetched.basics
            ratings = ratings + fetched.ratings
            genres = genres + fetched.genres
            prices = prices + fetched.prices
            publish()
            logRowsWithoutInfo(priceFetchOk = fetched.ok)
            maybeContinue()
        }
    }

    private val loggedMissing = HashSet<String>()

    /**
     * Logs once per id the Xbox rows that still lack a price or rating, with the reason (neither
     * DisplayCatalog nor the browse response had it, or the fetch failed), so a row shown
     * without them can be explained from a log.
     */
    private fun logRowsWithoutInfo(priceFetchOk: Boolean) {
        runCatching {
            for (id in xboxIds) {
                val key = id.uppercase(Locale.ROOT)
                val missing = ArrayList<String>()
                if (StorePrice.lookup(prices, id) == null && xboxInline[key]?.price == null) missing += "price"
                if (ratings[key] == null && xboxInline[key]?.rating == null) missing += "rating"
                if (missing.isEmpty() || !loggedMissing.add(key)) continue
                val why = if (!priceFetchOk) "catalog fetch failed" else "absent from catalog and browse (unreleased, unrated or free)"
                com.xstreaming.core.diag.Diagnostics.trace("chart", "xbox $key no ${missing.joinToString("/")}: $why")
            }
        }
    }

    private suspend fun ensureCloudTitleIds(ids: List<String>) {
        val wanted = ids.filter {
            val key = it.uppercase(Locale.ROOT)
            key !in xcloudByProductId && cloudRequested.add(key)
        }
        if (wanted.isEmpty()) return
        val lang = CatalogLocale.xcloudLang(container.settings.settings.value.preferredGameLanguage)
        val found = withContext(Dispatchers.IO) {
            val result = HashMap<String, String>()
            wanted.chunked(100).forEach { chunk ->
                XcloudCatalogClient.getCatalogGames(chunk, emptyMap(), lang).forEach { item ->
                    val productId = item["productId"] as? String ?: return@forEach
                    val cloudId = (item["XCloudTitleId"] as? String)?.takeIf { it.isNotEmpty() }
                        ?: (item["titleId"] as? String)?.takeIf { it.isNotEmpty() }
                        ?: return@forEach
                    result[productId.uppercase(Locale.ROOT)] = cloudId
                }
            }
            result
        }
        if (found.isEmpty()) return
        cloudTitleIds = cloudTitleIds + found
        xcloudLookup = StoreLogic.mergeXcloudLookup(xcloudByProductId, cloudTitleIds)
        publish()
    }

    private fun reloadSaved() {
        scope.launch {
            val (favorites, wishlist) = withContext(Dispatchers.IO) {
                library.store.favoriteKeys().toSet() to library.store.wishlist().map { it.key }.toSet()
            }
            favoriteKeys = favorites
            wishlistKeys = wishlist
            publish()
        }
    }

    private fun publish() {
        val availableOnly = if (provider == StoreProvider.XCLOUD) xboxAvailableOnly else gfnAvailableOnly
        val rows = if (provider == StoreProvider.XCLOUD) {
            StoreLogic.buildXboxStoreRows(xboxIds, xcloudLookup, prices, basics, xboxAvailableOnly, ratings, genres, xboxInline)
        } else {
            StoreLogic.buildGfnStoreRows(steamEntries, bySteamAppId)
        }
        val feed = feed(provider)
        mutableState.value = ChartUiState(
            provider = provider,
            kind = kind,
            saleOnly = saleOnly,
            availableOnly = availableOnly,
            rows = StoreLogic.visibleRows(rows, saleOnly, availableOnly),
            loading = feed.loading,
            loadingMore = feed.loadingMore,
            refreshing = refreshing,
            favoriteKeys = favoriteKeys,
            wishlistKeys = wishlistKeys,
        )
    }

    companion object {
        /** Both charts are deep live scans; cap what one session pages through. */
        const val MAX_CHART_ENTRIES = 3000

        /** Keep loading until at least this many rows show. */
        const val MIN_VISIBLE_ROWS = 15
    }
}

object ChartModule {
    @Volatile
    private var instance: Pair<AppContainer, ChartController>? = null

    fun get(container: AppContainer): ChartController {
        instance?.let { (owner, controller) -> if (owner === container) return controller }
        return synchronized(this) {
            instance?.takeIf { it.first === container }?.second
                ?: ChartController(container).also { instance = container to it }
        }
    }
}

/** The charts' list scroll states, one per tab and chart, kept for the life of the controller. */
internal class ChartListStates {
    private val states = HashMap<Pair<StoreProvider, ChartKind>, LazyListState>()

    fun get(provider: StoreProvider, kind: ChartKind): LazyListState =
        states.getOrPut(provider to kind) { LazyListState() }
}
