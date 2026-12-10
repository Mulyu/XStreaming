package com.xstreaming.chart

import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.normalizeTitle
import com.xstreaming.library.WishlistEntry
import com.xstreaming.library.WishlistLogic
import com.xstreaming.library.WishlistRefs
import com.xstreaming.library.WishlistSnapshot
import java.util.Locale

enum class StoreProvider { XCLOUD, GFN }

/**
 * One row of a store chart (storeLogic.ts's StoreRow). [catalogTitle] is the
 * account's catalog entry the row opens and launches; null when the title
 * isn't in it (shown dimmed, nothing to launch). [id] is the store's own id
 * (Xbox product id / Steam app id): two listings can share a title.
 */
data class StoreRow(
    val id: String,
    val rank: Int,
    val title: String,
    val imageUrl: String? = null,
    val price: String? = null,
    val originalPrice: String? = null,
    /** Whole-number percent off when on sale. */
    val discountPercent: Int? = null,
    val rating: StoreRating? = null,
    /** The store's genres as it names them (Xbox's are English tokens, see [XboxGenres]). */
    val genres: List<String>? = null,
    val catalogTitle: CatalogTitle? = null,
    /** A free game (price 0): shown as "Free" rather than no price at all. */
    val free: Boolean = false,
)

/** Pure matching and paging rules of the Store screen (port of pages/chart/storeLogic.ts). */
object StoreLogic {
    /**
     * Whether another page is worth asking for after one that left the cursor
     * at [cumulativeStart]. A short page is not the end (Steam often returns
     * 95-98 of 100 mid-list); only an empty page or reaching the total is.
     */
    fun hasMorePages(entriesLength: Int, cumulativeStart: Int, totalCount: Int?): Boolean {
        if (entriesLength == 0) return false
        return totalCount == null || cumulativeStart < totalCount
    }

    /** Keeps the first item per key, in order (rankings reshuffle between pages). */
    fun <T> dedupeByKey(items: List<T>, keyOf: (T) -> String): List<T> {
        val seen = HashSet<String>()
        return items.filter { seen.add(keyOf(it)) }
    }

    fun starsRating(info: RatingInfo?): StoreRating? = info?.let { StoreRating.Stars(it.average, it.count) }

    /** The account's xCloud titles by uppercase Store product id. */
    fun xcloudByProductId(titles: List<CatalogTitle>): Map<String, CatalogTitle> {
        val map = LinkedHashMap<String, CatalogTitle>()
        titles.forEach { title ->
            val id = title.xcloud?.productId?.takeIf { it.isNotEmpty() } ?: return@forEach
            map.putIfAbsent(id.uppercase(Locale.ROOT), title)
        }
        return map
    }

    /** GFN titles by Steam app id, for matching Steam's chart. */
    fun gfnBySteamAppId(titles: List<CatalogTitle>): Map<String, CatalogTitle> {
        val map = HashMap<String, CatalogTitle>()
        titles.forEach { title ->
            title.gfn?.variants?.forEach { variant ->
                variant.steamAppId?.takeIf { it.isNotEmpty() }?.let { map.putIfAbsent(it, title) }
            }
        }
        return map
    }

    /**
     * The browse endpoint can list a title under another edition's product id
     * than the account's catalog holds. [cloudTitleIds] maps such browse ids to
     * the xCloud title id Microsoft's catalog gives them; each resolves to the
     * account's catalog entry streaming that same title (mergeXcloudLookup).
     */
    fun mergeXcloudLookup(
        byProductId: Map<String, CatalogTitle>,
        cloudTitleIds: Map<String, String>,
    ): Map<String, CatalogTitle> {
        if (cloudTitleIds.isEmpty()) return byProductId
        val byStreamingId = HashMap<String, CatalogTitle>()
        byProductId.values.forEach { title ->
            val sid = title.xcloud?.streamingId?.takeIf { it.isNotEmpty() } ?: return@forEach
            byStreamingId.putIfAbsent(sid.uppercase(Locale.ROOT), title)
        }
        val merged = LinkedHashMap(byProductId)
        cloudTitleIds.forEach { (id, cloudId) ->
            val key = id.uppercase(Locale.ROOT)
            if (key in merged) return@forEach
            byStreamingId[cloudId.uppercase(Locale.ROOT)]?.let { merged[key] = it }
        }
        return merged
    }

    /**
     * Xbox browse ids matched against the account's catalog, keeping the
     * chart's own rank. An id the catalog lacks becomes a dimmed row once its
     * [basics] are known, unless [availableOnly].
     */
    fun buildXboxStoreRows(
        productIds: List<String>,
        lookup: Map<String, CatalogTitle>,
        prices: Map<String, PriceInfo>,
        basics: Map<String, ProductBasics> = emptyMap(),
        availableOnly: Boolean = true,
        ratings: Map<String, RatingInfo> = emptyMap(),
        genres: Map<String, String> = emptyMap(),
        inline: Map<String, XboxInline> = emptyMap(),
    ): List<StoreRow> {
        val rows = ArrayList<StoreRow>()
        productIds.forEachIndexed { index, productId ->
            val key = productId.uppercase(Locale.ROOT)
            val title = lookup[key]
            val fromBrowse = inline[key]
            val extra = if (title == null && !availableOnly) {
                basics[key] ?: fromBrowse?.title?.let { ProductBasics(it, fromBrowse.imageUrl) }
            } else {
                null
            }
            if (title == null && extra == null) return@forEachIndexed
            // DisplayCatalog first; the browse response's own figures when it has nothing for the id.
            val price = StorePrice.lookup(prices, productId) ?: fromBrowse?.price
            val sale = StorePrice.isSaleForDisplay(price)
            val free = price != null && price.listPrice <= 0.0
            rows += StoreRow(
                id = productId,
                rank = index + 1,
                // The edition's own name as the Store lists it ("... 無料スターターパック"); the catalog's name
                // is for the game as a whole and would hide which edition this row (and its price) is.
                title = fromBrowse?.title?.takeIf { it.isNotBlank() } ?: title?.title ?: extra!!.title,
                imageUrl = if (title != null) title.imageUrl else extra!!.imageUrl,
                price = price?.takeUnless { free }?.let { StorePrice.formatPrice(it.listPrice, it.currencyCode) },
                free = free,
                originalPrice = if (price != null && sale) StorePrice.formatPrice(price.msrp, price.currencyCode) else null,
                discountPercent = if (price != null && sale) StorePrice.discountPercent(price) else null,
                rating = starsRating(ratings[key] ?: fromBrowse?.rating),
                genres = (genres[key] ?: fromBrowse?.genre)?.let { listOf(it) },
                catalogTitle = title,
            )
        }
        return rows
    }

    /**
     * Every Steam chart entry is a row (Steam's chart carries its own display
     * data); matched against GFN's catalog only to attach a launchable title.
     */
    fun buildGfnStoreRows(entries: List<SteamChartEntry>, bySteamAppId: Map<String, CatalogTitle>): List<StoreRow> =
        entries.mapIndexed { index, entry ->
            StoreRow(
                id = entry.appId,
                rank = index + 1,
                title = entry.title,
                imageUrl = entry.imageUrl,
                price = entry.price,
                originalPrice = entry.originalPrice,
                discountPercent = entry.discountPercent?.takeIf { it > 0 },
                rating = entry.rating,
                catalogTitle = bySteamAppId[entry.appId],
            )
        }

    /** The rows left after the On sale and Available filters. */
    fun visibleRows(rows: List<StoreRow>, saleOnly: Boolean, availableOnly: Boolean): List<StoreRow> =
        rows.filter { (!saleOnly || it.originalPrice != null) && (!availableOnly || it.catalogTitle != null) }

    /** The key a row is saved and opened under: its catalog title's, else its normalized name. */
    fun rowKey(row: StoreRow): String = row.catalogTitle?.key ?: normalizeTitle(row.title)

    fun rowRefs(row: StoreRow, provider: StoreProvider): WishlistRefs =
        if (provider == StoreProvider.XCLOUD) WishlistRefs(xbox = row.id) else WishlistRefs(steam = row.id)

    /** What the row showed, saved with a wishlisted title as its last-seen price. */
    fun rowSnapshot(row: StoreRow): WishlistSnapshot =
        WishlistSnapshot(price = row.price, originalPrice = row.originalPrice, discountPercent = row.discountPercent ?: 0)

    /** The wishlist entry a row adds (buildWishlistEntry with the row's ids and price). */
    fun wishlistEntry(row: StoreRow, provider: StoreProvider, now: Long): WishlistEntry {
        val refs = rowRefs(row, provider)
        val title = row.catalogTitle
        if (title != null) {
            val base = WishlistLogic.entryFor(title, now)
            return base.copy(refs = (base.refs ?: WishlistRefs()).mergedWith(refs), snapshot = rowSnapshot(row))
        }
        return WishlistEntry(
            key = rowKey(row),
            title = row.title,
            imageUrl = row.imageUrl,
            addedAt = now,
            refs = refs,
            snapshot = rowSnapshot(row),
        )
    }

    /** The store's own page for a row, for a title neither the catalog nor the wishlist holds. */
    fun storeUrl(row: StoreRow, provider: StoreProvider): String = when (provider) {
        StoreProvider.XCLOUD -> "https://www.xbox.com/games/store/-/${row.id}"
        StoreProvider.GFN -> "https://store.steampowered.com/app/${row.id}"
    }
}
