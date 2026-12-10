package com.xstreaming.catalog

import java.util.Locale

/**
 * Port of the RN app's storePrice.ts extractDetails: the display fields of one
 * Microsoft Store (DisplayCatalog) product. Pure, so it runs on the product
 * tree the streaming parser hands over and keeps nothing of it.
 */
internal object MsStoreDetails {
    /** Canonical id -> the DisplayCatalog attribute names that imply it, in display order. */
    private val CAPABILITIES: List<Pair<String, Set<String>>> = listOf(
        "single" to setOf("SinglePlayer"),
        // The RN list only had "MultiPlayer"; real products use the Xbl* names.
        "multi" to setOf("MultiPlayer", "XblOnlineMultiPlayer", "XblLocalMultiPlayer"),
        "coop" to setOf(
            "CoOp", "Coop", "CoOperativeGaming", "LocalCoOp", "OnlineCoOp", "SharedSplitScreen",
            "XblOnlineCoop", "XblLocalCoop", "XblCrossPlatformCoop",
        ),
        "crossplat" to setOf("CrossPlatformMultiPlayer", "XblCrossPlatformMultiplayer", "XblCrossPlatformMultiPlayer"),
        "optimized" to setOf("ConsoleGen9Optimized", "XboxConsoleGenOptimized"),
        "4k" to setOf("Capability4k", "4k", "4K"),
        "hdr" to setOf("CapabilityHDR"),
        "dolbyvision" to setOf("CapabilityDolbyVision"),
        "atmos" to setOf("DolbyAtmos"),
        "dtsx" to setOf("DTSX"),
        "spatial" to setOf("SpatialSound"),
        "achievements" to setOf("XblAchievements"),
        "cloudsaves" to setOf("XblCloudSaves"),
    )

    /** Preferred content-rating board per market; anything else falls back to [RATING_FALLBACK]. */
    private val MARKET_RATING_SYSTEM = mapOf(
        "US" to "ESRB", "CA" to "ESRB", "MX" to "ESRB", "AR" to "ESRB", "CL" to "ESRB", "CO" to "ESRB",
        "BR" to "DJCTQ", "JP" to "CERO", "KR" to "GRB", "TW" to "CSRR", "AU" to "COB-AU", "NZ" to "OFLC-NZ", "DE" to "USK",
    )
    private val RATING_FALLBACK = listOf("PEGI", "ESRB", "USK", "IARC")

    // The store's own image service scales on request: a 3840x2160 screenshot is
    // ~950KB as is, ~290KB at 1920x1080 and ~30KB at 480x270.
    private const val FULL_PARAMS = "w=1920&h=1080&q=85&mode=scale&format=jpg"
    private const val THUMB_PARAMS = "w=480&h=270&q=80&mode=scale&format=jpg"
    private val ISO_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun extract(product: Map<*, *>, market: String): TitleDetails? {
        val lp = (product["LocalizedProperties"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: return null
        val images = (lp["Images"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
        val screenshots = images
            .filter { it["ImagePurpose"] == "Screenshot" }
            .mapNotNull { absUri(it["Uri"]) }
            .distinct()
            .map { MediaImage(url = scaled(it, FULL_PARAMS), thumbUrl = scaled(it, THUMB_PARAMS), source = MediaSource.MS_STORE) }
        val attributes = ((product["Properties"] as? Map<*, *>)?.get("Attributes") as? List<*>).orEmpty()
            .mapNotNull { (it as? Map<*, *>)?.get("Name") as? String }
            .toSet()
        val capabilities = CAPABILITIES.filter { (_, names) -> names.any { it in attributes } }.map { it.first }
        // CMSVideos is where the Store keeps its trailers (HLS and DASH); the older Videos list is
        // usually empty but is still read.
        val cmsTrailers = (lp["CMSVideos"] as? List<*>).orEmpty().mapNotNull { video ->
            val map = video as? Map<*, *> ?: return@mapNotNull null
            if ((map["VideoPurpose"] as? String)?.let { !it.equals("trailer", ignoreCase = true) } == true) return@mapNotNull null
            val hls = (map["HLS"] as? String)?.takeIf { it.isNotBlank() }
            val dash = (map["DASH"] as? String)?.takeIf { it.isNotBlank() }
            if (hls == null && dash == null) return@mapNotNull null
            TitleTrailer(
                hlsUrl = hls,
                dashUrl = dash,
                previewUrl = absUri((map["PreviewImage"] as? Map<*, *>)?.get("Uri")),
                name = (map["Caption"] as? String)?.takeIf { it.isNotBlank() },
                source = MediaSource.MS_STORE,
            )
        }
        val trailers = cmsTrailers + (lp["Videos"] as? List<*>).orEmpty().mapNotNull { video ->
            val map = video as? Map<*, *> ?: return@mapNotNull null
            val uri = absUri(map["Uri"]) ?: return@mapNotNull null
            val path = uri.substringBefore('?').lowercase(Locale.ROOT)
            TitleTrailer(
                hlsUrl = uri.takeIf { path.endsWith(".m3u8") },
                dashUrl = uri.takeIf { path.endsWith(".mpd") },
                mp4Url = uri.takeIf { !path.endsWith(".m3u8") && !path.endsWith(".mpd") },
                previewUrl = absUri((map["PreviewImage"] as? Map<*, *>)?.get("Uri")),
                name = null,
                source = MediaSource.MS_STORE,
            )
        }
        val marketProps = (product["MarketProperties"] as? List<*>)?.firstOrNull() as? Map<*, *>
        val short = HtmlText.plain(lp["ShortDescription"] as? String)
        val description = HtmlText.plain(lp["ProductDescription"] as? String) ?: short
        return TitleDetails(
            tagline = short,
            description = description,
            developer = (lp["DeveloperName"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            publisher = (lp["PublisherName"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            releaseDate = isoDate(marketProps?.get("OriginalReleaseDate")),
            ageRating = ratingBoard(marketProps, market),
            capabilities = capabilities,
            screenshots = screenshots,
            trailers = trailers,
        )
    }

    /** DisplayCatalog URIs come protocol-relative ("//store-images..."). */
    fun absUri(uri: Any?): String? {
        val text = (uri as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            text.startsWith("//") -> "https:$text"
            text.startsWith("http") -> text
            else -> "https://" + text.trimStart('/')
        }
    }

    private fun scaled(url: String, params: String): String =
        if (url.contains("store-images.s-microsoft.com") && '?' !in url) "$url?$params" else url

    // DisplayCatalog writes placeholders such as 1753-01-01 or 9999-12-31 for unknown dates.
    private fun isoDate(value: Any?): String? =
        (value as? String)?.take(10)?.takeIf { ISO_DATE.matches(it) && it.take(4).toInt() in 1970..2100 }

    private fun ratingBoard(marketProps: Map<*, *>?, market: String): AgeRating? {
        val list = (marketProps?.get("ContentRatings") as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
        if (list.isEmpty()) return null
        val bySystem = LinkedHashMap<String, Map<*, *>>()
        for (rating in list) {
            (rating["RatingSystem"] as? String)?.takeIf { it.isNotEmpty() }?.let { bySystem.putIfAbsent(it, rating) }
        }
        val order = listOfNotNull(MARKET_RATING_SYSTEM[market.uppercase(Locale.ROOT)]) + RATING_FALLBACK +
            listOfNotNull(list.first()["RatingSystem"] as? String)
        for (system in order) {
            val entry = bySystem[system] ?: continue
            val id = entry["RatingId"] as? String ?: continue
            // RatingId is "SYSTEM:LEVEL", e.g. "PEGI:18".
            val level = id.substringAfter(':', "").trim()
            if (level.isEmpty()) continue
            return AgeRating(system, level)
        }
        return null
    }
}
