package com.xstreaming.catalog

import com.xstreaming.chart.StoreRating

/**
 * What the title detail screen shows beyond the catalog entry itself, merged
 * from Microsoft Store (DisplayCatalog), GeForce NOW and Steam. Every field is
 * optional: a title may be on one service only, and a source that fails leaves
 * its part out. Built by [TitleDetailsRepository].
 */
data class TitleDetails(
    /** One or two sentences (the stores' short description). */
    val tagline: String? = null,
    /** Plain text; HTML from a source is already stripped. */
    val description: String? = null,
    val developer: String? = null,
    val publisher: String? = null,
    /** yyyy-MM-dd. */
    val releaseDate: String? = null,
    val ageRating: AgeRating? = null,
    /**
     * Canonical feature ids in display order: single, multi, coop, crossplat,
     * optimized, 4k, hdr, dolbyvision, atmos, dtsx, spatial, achievements, cloudsaves.
     */
    val capabilities: List<String> = emptyList(),
    val screenshots: List<MediaImage> = emptyList(),
    /** Best first. */
    val trailers: List<TitleTrailer> = emptyList(),
    /** Steam's review verdict (Microsoft Store's stars come with the prices instead). */
    val steamRating: StoreRating? = null,
) {
    val isEmpty: Boolean
        get() = tagline == null && description == null && developer == null && publisher == null &&
            releaseDate == null && ageRating == null && capabilities.isEmpty() &&
            screenshots.isEmpty() && trailers.isEmpty() && steamRating == null
}

enum class MediaSource { MS_STORE, GFN, STEAM }

data class MediaImage(
    /** Full-screen size (at most 1920x1080). */
    val url: String,
    /** Small preview for thumbnail strips, when the source can scale (about 480 wide). */
    val thumbUrl: String? = null,
    val source: MediaSource,
)

data class TitleTrailer(
    /** HLS master playlist (Steam). Playing it needs an HLS-capable player. */
    val hlsUrl: String? = null,
    val dashUrl: String? = null,
    val previewUrl: String? = null,
    val name: String? = null,
    val source: MediaSource,
    /** A plain progressive file (Microsoft Store videos, when a product has any). */
    val mp4Url: String? = null,
)

/** The region-appropriate content rating, e.g. CERO / "B" or PEGI / "18". */
data class AgeRating(val system: String, val level: String)

/**
 * How the sources combine. The first source that has a value wins for the
 * single-valued fields; lists are concatenated in source order.
 */
object TitleDetailsMerge {
    const val MAX_SCREENSHOTS = 12
    const val MAX_DESCRIPTION_CHARS = 4000

    /** Microsoft Store first, then GFN, then Steam. */
    fun merge(ms: TitleDetails?, gfn: TitleDetails?, steam: TitleDetails?): TitleDetails {
        val ordered = listOfNotNull(ms, gfn, steam)
        fun <T> first(pick: (TitleDetails) -> T?): T? = ordered.firstNotNullOfOrNull(pick)

        val screenshots = LinkedHashMap<String, MediaImage>()
        for (source in ordered) {
            for (image in source.screenshots) {
                if (screenshots.size >= MAX_SCREENSHOTS) break
                screenshots.putIfAbsent(image.url.substringBefore('?'), image)
            }
        }
        // Steam's trailers are the ones that exist in practice, so they lead.
        val trailers = (listOfNotNull(steam) + listOfNotNull(ms)).flatMap { it.trailers }
        return TitleDetails(
            tagline = first { it.tagline.clean() },
            description = first { it.description.clean() }?.let { truncate(it, MAX_DESCRIPTION_CHARS) },
            developer = first { it.developer.clean() },
            publisher = first { it.publisher.clean() },
            releaseDate = first { it.releaseDate.clean() },
            ageRating = first { it.ageRating },
            capabilities = first { it.capabilities.takeIf(List<String>::isNotEmpty) } ?: emptyList(),
            screenshots = screenshots.values.toList(),
            trailers = trailers,
            steamRating = first { it.steamRating },
        )
    }

    /** At most [max] UTF-16 units, never ending inside a surrogate pair. */
    fun truncate(text: String, max: Int): String {
        if (text.length <= max) return text
        val end = if (Character.isHighSurrogate(text[max - 1])) max - 1 else max
        return text.substring(0, end)
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}
