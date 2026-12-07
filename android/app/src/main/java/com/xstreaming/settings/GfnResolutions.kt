package com.xstreaming.settings

/**
 * The streaming resolutions offered for GeForce NOW, and how they read in the picker.
 *
 * The stored value stays the plain "WxH" string (`gfn_resolution`); the three values the picker
 * has always offered ("1280x720", "1920x1080", "2560x1440") are all still in the list, so nothing
 * stored needs migrating. Every entry flows through the same path: CloudMatch's monitor settings
 * and `clientPhysicalResolution`, then the nvst SDP's viewport, all parsed from that one string.
 */
data class GfnResolution(val width: Int, val height: Int) {
    val value: String get() = "${width}x$height"
    val ratio: String get() = aspectRatioLabel(width, height)
    val label: String get() = resolutionLabel(width, height)
}

/** Grouped by ratio, then by size: the order the picker shows them. */
val GFN_RESOLUTIONS: List<GfnResolution> = listOf(
    // 16:9
    GfnResolution(1280, 720),
    GfnResolution(1600, 900),
    GfnResolution(1920, 1080),
    GfnResolution(2560, 1440),
    GfnResolution(3840, 2160),
    // 16:10
    GfnResolution(1280, 800),
    GfnResolution(1440, 900),
    GfnResolution(1680, 1050),
    GfnResolution(1920, 1200),
    GfnResolution(2560, 1600),
    // 4:3
    GfnResolution(1024, 768),
    GfnResolution(1280, 960),
    GfnResolution(1440, 1080),
    GfnResolution(1600, 1200),
    // 21:9 ultrawide
    GfnResolution(2560, 1080),
    GfnResolution(3440, 1440),
    GfnResolution(3840, 1600),
    // 32:9 super ultrawide
    GfnResolution(3840, 1080),
    GfnResolution(5120, 1440),
)

private data class KnownRatio(val label: String, val min: Double, val max: Double)

// Ranges rather than exact values: "21:9" panels are really 64:27 .. 12:5, and 1366x768 is
// 683:384 but still sold as 16:9.
private val KNOWN_RATIOS = listOf(
    KnownRatio("5:4", 1.24, 1.26),
    KnownRatio("4:3", 1.32, 1.34),
    KnownRatio("3:2", 1.49, 1.51),
    KnownRatio("16:10", 1.59, 1.61),
    KnownRatio("16:9", 1.77, 1.79),
    KnownRatio("21:9", 2.30, 2.45),
    KnownRatio("32:9", 3.54, 3.57),
)

private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

/** "16:9", "4:3", "21:9", ...; anything else falls back to the reduced "W:H". */
fun aspectRatioLabel(width: Int, height: Int): String {
    if (width <= 0 || height <= 0) return ""
    val r = width.toDouble() / height
    KNOWN_RATIOS.firstOrNull { r >= it.min && r <= it.max }?.let { return it.label }
    val g = gcd(width, height)
    return "${width / g}:${height / g}"
}

/**
 * "1080P · 16:9" for the familiar 16:9 sizes, "1920x1200 · 16:10" otherwise. 2160 reads as "4K",
 * like the rest of the app's labels. Returns "" for a non-positive size.
 */
fun resolutionLabel(width: Int, height: Int): String {
    if (width <= 0 || height <= 0) return ""
    val ratio = aspectRatioLabel(width, height)
    val name = when {
        ratio == "16:9" && height == 2160 -> "4K"
        ratio == "16:9" -> "${height}P"
        else -> "${width}x$height"
    }
    return "$name · $ratio"
}

/** Parses "WxH"; null when it is not two positive integers. */
fun parseGfnResolution(value: String): GfnResolution? {
    val parts = value.split("x")
    val w = parts.getOrNull(0)?.trim()?.toIntOrNull()
    val h = parts.getOrNull(1)?.trim()?.toIntOrNull()
    if (parts.size != 2 || w == null || h == null || w <= 0 || h <= 0) return null
    return GfnResolution(w, h)
}
