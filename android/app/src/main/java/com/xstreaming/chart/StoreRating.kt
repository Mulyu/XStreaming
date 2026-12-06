package com.xstreaming.chart

import com.google.gson.JsonObject
import com.xstreaming.R

/**
 * A store's user rating, in the shape each store gives it (port of
 * entities/catalog-title/model/storeRating.ts): Xbox publishes an average out
 * of five stars, Steam a verdict ("Very Positive", "賛否両論") with the share
 * of positive reviews behind it.
 */
sealed class StoreRating {
    abstract val count: Long?

    data class Stars(val average: Double, override val count: Long? = null) : StoreRating()

    data class Review(
        val label: String,
        val sentiment: Sentiment,
        /** Share of positive reviews, 0-100. */
        val percent: Int? = null,
        override val count: Long? = null,
    ) : StoreRating()

    enum class Sentiment(val json: String) {
        POSITIVE("positive"),
        MIXED("mixed"),
        NEGATIVE("negative"),
        ;

        companion object {
            fun of(value: String?): Sentiment? = values().firstOrNull { it.json == value }
        }
    }

    /** The JSON shape the RN app caches (`{kind:'review', label, sentiment, percent?, count?}`). */
    fun toJson(): JsonObject = JsonObject().apply {
        when (val rating = this@StoreRating) {
            is Stars -> {
                addProperty("kind", "stars")
                addProperty("average", rating.average)
                rating.count?.let { addProperty("count", it) }
            }
            is Review -> {
                addProperty("kind", "review")
                addProperty("label", rating.label)
                addProperty("sentiment", rating.sentiment.json)
                rating.percent?.let { addProperty("percent", it) }
                rating.count?.let { addProperty("count", it) }
            }
        }
    }

    companion object {
        fun fromJson(obj: JsonObject): StoreRating? {
            fun str(name: String): String? =
                obj.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            fun num(name: String): Number? =
                obj.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asNumber
            return when (str("kind")) {
                "stars" -> num("average")?.let { Stars(it.toDouble(), num("count")?.toLong()) }
                "review" -> {
                    val label = str("label")?.takeIf { it.isNotEmpty() } ?: return null
                    val sentiment = Sentiment.of(str("sentiment")) ?: return null
                    Review(label, sentiment, num("percent")?.toInt(), num("count")?.toLong())
                }
                else -> null
            }
        }
    }
}

/**
 * Xbox's DisplayCatalog hands out its genre as one English token; these are
 * the ones seen (storeRating.ts's XBOX_GENRE_KEYS). Anything else is shown as
 * the store wrote it.
 */
object XboxGenres {
    private val LABELS = mapOf(
        "Action & adventure" to R.string.chart_genre_action_adventure,
        "Card & board" to R.string.chart_genre_card_board,
        "Classics" to R.string.chart_genre_classics,
        "Family & kids" to R.string.chart_genre_family_kids,
        "Fighting" to R.string.chart_genre_fighting,
        "Multi-player online battle arena" to R.string.chart_genre_moba,
        "Music" to R.string.chart_genre_music,
        "Platformer" to R.string.chart_genre_platformer,
        "Puzzle & trivia" to R.string.chart_genre_puzzle_trivia,
        "Racing & flying" to R.string.chart_genre_racing_flying,
        "Role playing" to R.string.chart_genre_role_playing,
        "Shooter" to R.string.chart_genre_shooter,
        "Simulation" to R.string.chart_genre_simulation,
        "Sports" to R.string.chart_genre_sports,
        "Strategy" to R.string.chart_genre_strategy,
    )

    /** The translated label's resource, or null to show [category] as is. */
    fun labelRes(category: String): Int? = LABELS[category]
}
