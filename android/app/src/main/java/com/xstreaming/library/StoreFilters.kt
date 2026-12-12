package com.xstreaming.library

import com.xstreaming.catalog.SteamReviewSummary
import java.util.Locale

/**
 * The Store tab's two number filters, as pure rules: the price ceiling slider and the rating
 * floor, expressed in Steam's review verdicts (Xbox's stars are mapped onto the same scale).
 */

/**
 * The price slider: [STEPS] equal steps from free to [STEPS] x [step]. The last position is "no
 * limit" (JPY: 10,000 or more shows everything); every other position is a ceiling on the
 * current price, and position 0 is free only.
 */
data class PriceScale(val currency: String, val step: Double) {
    /** The ceiling at [position] (0..[STEPS]); null at the last position, which shows everything. */
    fun limit(position: Int): Double? = if (position >= STEPS) null else position.coerceAtLeast(0) * step

    /** The largest priced position's amount, the figure the "no limit" end is labelled with. */
    val top: Double get() = STEPS * step

    companion object {
        const val STEPS = 20

        /** The slider's last position: no limit. */
        const val NO_LIMIT = STEPS

        /** What one step is worth where a currency's prices are on a very different scale from the default. */
        private val STEP_BY_CURRENCY = mapOf(
            "JPY" to 500.0,
            "KRW" to 5000.0,
            "TWD" to 100.0,
            "CNY" to 25.0,
            "HKD" to 25.0,
            "INR" to 250.0,
            "RUB" to 250.0,
            "THB" to 100.0,
            "PHP" to 250.0,
            "CLP" to 5000.0,
            "VND" to 100_000.0,
        )

        /** USD, EUR, GBP and the other two-decimal currencies: 5 a step, up to 100. */
        private const val DEFAULT_STEP = 5.0

        fun of(currencyCode: String?): PriceScale {
            val code = currencyCode?.uppercase(Locale.ROOT).orEmpty()
            return PriceScale(code, STEP_BY_CURRENCY[code] ?: DEFAULT_STEP)
        }

        /**
         * The currency the slider speaks: the one the Store's own prices come in, then Steam's,
         * then the device's. [xbox] and [steam] are the currency codes seen in the loaded prices.
         */
        fun currencyFor(xbox: String?, steam: String?, device: String?): String =
            listOf(xbox, steam, device).firstOrNull { !it.isNullOrEmpty() }?.uppercase(Locale.ROOT) ?: "USD"
    }
}

/**
 * Steam's user-review verdicts, worst to best. The order is the filter's order: asking for
 * [MOSTLY_POSITIVE] keeps every verdict from there up.
 */
enum class RatingTier {
    OVERWHELMINGLY_NEGATIVE,
    VERY_NEGATIVE,
    NEGATIVE,
    MOSTLY_NEGATIVE,
    MIXED,
    MOSTLY_POSITIVE,
    POSITIVE,
    VERY_POSITIVE,
    OVERWHELMINGLY_POSITIVE,
    ;

    companion object {
        /** Fewer reviews than this earn no verdict on Steam. */
        const val MIN_REVIEWS = 10L

        /**
         * The verdict Steam shows for [percent] positive among [count] reviews (Steam's published
         * rules); null below [MIN_REVIEWS]. An unknown count counts as 50 so a high score can still
         * read "very positive" but never "overwhelmingly".
         */
        fun of(percent: Double, count: Long?): RatingTier? {
            val n = count ?: 50L
            if (n < MIN_REVIEWS || percent.isNaN()) return null
            return when {
                percent >= 95.0 && n >= 500 -> OVERWHELMINGLY_POSITIVE
                percent >= 80.0 && n >= 50 -> VERY_POSITIVE
                percent >= 80.0 -> POSITIVE
                percent >= 70.0 -> MOSTLY_POSITIVE
                percent >= 40.0 -> MIXED
                percent >= 20.0 -> MOSTLY_NEGATIVE
                n >= 500 -> OVERWHELMINGLY_NEGATIVE
                n >= 50 -> VERY_NEGATIVE
                else -> NEGATIVE
            }
        }

        /** [percent] 0..100 positive among [positive] + [negative] reviews. */
        fun ofCounts(positive: Long, negative: Long): RatingTier? {
            val total = positive + negative
            if (total <= 0) return null
            return of(positive * 100.0 / total, total)
        }

        /**
         * An Xbox star average (1..5) as the positive share Steam would show: piecewise linear
         * through (1.0 -> 0%), (2.0 -> 20%), (2.8 -> 40%), (3.5 -> 70%), (4.2 -> 80%), (4.6 -> 95%),
         * (5.0 -> 100%). Xbox scores sit high: 4.2 stars is about "80% positive", 3.5 about 70%.
         */
        fun xboxPercent(stars: Double): Double {
            if (stars.isNaN()) return Double.NaN
            val points = XBOX_STAR_POINTS
            if (stars <= points.first().first) return points.first().second
            if (stars >= points.last().first) return points.last().second
            for (i in 1 until points.size) {
                val (x1, y1) = points[i]
                if (stars <= x1) {
                    val (x0, y0) = points[i - 1]
                    return y0 + (stars - x0) / (x1 - x0) * (y1 - y0)
                }
            }
            return points.last().second
        }

        /** The verdict an Xbox [average] stars over [count] ratings maps to. */
        fun ofXbox(average: Double, count: Long?): RatingTier? =
            if (average <= 0.0) null else of(xboxPercent(average), count)

        private val XBOX_STAR_POINTS = listOf(
            1.0 to 0.0,
            2.0 to 20.0,
            2.8 to 40.0,
            3.5 to 70.0,
            4.2 to 80.0,
            4.6 to 95.0,
            5.0 to 100.0,
        )
    }
}

/**
 * The rating slider's positions: no filter, then the lowest verdict still shown. Position 0 is
 * "any"; the last is only "overwhelmingly positive".
 */
object RatingFloor {
    val TIERS: List<RatingTier?> = listOf(
        null,
        RatingTier.MIXED,
        RatingTier.MOSTLY_POSITIVE,
        RatingTier.POSITIVE,
        RatingTier.VERY_POSITIVE,
        RatingTier.OVERWHELMINGLY_POSITIVE,
    )
    val MAX_POSITION: Int get() = TIERS.lastIndex

    fun at(position: Int): RatingTier? = TIERS[position.coerceIn(0, MAX_POSITION)]

    /** Whether [tier] clears the floor at [position]; a title with no verdict never does. */
    fun passes(position: Int, tier: RatingTier?): Boolean {
        val floor = at(position) ?: return true
        return tier != null && tier >= floor
    }
}

/** The verdict a Steam review summary maps to. */
val SteamReviewSummary.tier: RatingTier? get() = RatingTier.ofCounts(positive, negative)
