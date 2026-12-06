package com.xstreaming.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from src/features/store-charts/api/__tests__/steamCharts.test.ts. */
class SteamChartsTest {
    private fun row(inner: String) = "<a href=\"https://store.steampowered.com/app/$inner</a>"
    private fun parse(html: String) = SteamChartClient.parseResultsHtml(html)

    @Test fun parsesARegularPricedGame() {
        val html = row(
            "570/Dota_2/?snr=1\" data-ds-appid=\"570\">" +
                "<img src=\"https://cdn.example.com/570/capsule.jpg\">" +
                "<span class=\"title\">Dota 2</span>" +
                "<div class=\"discount_final_price\">\$0.00</div>",
        )
        assertEquals(
            listOf(SteamChartEntry("570", "Dota 2", "https://cdn.example.com/570/capsule.jpg", "\$0.00")),
            parse(html),
        )
    }

    @Test fun parsesADiscountedGame() {
        val html = row(
            "1091500/Cyberpunk_2077/\">" +
                "<img src=\"https://cdn.example.com/1091500/capsule.jpg\">" +
                "<span class=\"title\">Cyberpunk 2077</span>" +
                "<div class=\"discount_pct\">-50%</div>" +
                "<div class=\"discount_original_price\">\$59.99</div>" +
                "<div class=\"discount_final_price\">\$29.99</div>",
        )
        assertEquals(
            listOf(
                SteamChartEntry(
                    "1091500", "Cyberpunk 2077", "https://cdn.example.com/1091500/capsule.jpg",
                    "\$29.99", "\$59.99", 50,
                ),
            ),
            parse(html),
        )
    }

    @Test fun readsThePercentWhenTheElementCarriesAttributes() {
        val html = row(
            "3259780/FF/\">" +
                "<span class=\"title\">Resonance</span>" +
                "<div class=\"discount_block search_discount_block no_discount\" data-discount=\"0\">" +
                "<div class=\"discount_final_price\">¥767,800</div></div>",
        ) + row(
            "3002650/Sale/\">" +
                "<span class=\"title\">On Sale</span>" +
                "<div class=\"discount_block search_discount_block\" data-discount=\"70\">" +
                "<div class=\"discount_pct\" aria-hidden=\"true\">-70%</div>" +
                "<div class=\"discount_prices\" aria-hidden=\"true\">" +
                "<div class=\"discount_original_price\">¥8,778</div>" +
                "<div class=\"discount_final_price\">¥2,633</div></div></div>",
        )
        val (full, sale) = parse(html)
        assertNull(full.discountPercent)
        assertEquals("¥2,633", sale.price)
        assertEquals("¥8,778", sale.originalPrice)
        assertEquals(70, sale.discountPercent)
    }

    @Test fun fallsBackToDataDiscount() {
        val html = row(
            "1/X/\"><span class=\"title\">X</span>" +
                "<div class=\"discount_block\" data-discount=\"35\">" +
                "<div class=\"discount_final_price\">\$6.50</div></div>",
        )
        assertEquals(35, parse(html)[0].discountPercent)
    }

    @Test fun parsesAFreeGame() {
        val html = row(
            "440/Team_Fortress_2/\"><span class=\"title\">Team Fortress 2</span>" +
                "<div class=\"discount_final_price\">Free To Play</div>",
        )
        val e = parse(html)[0]
        assertEquals("440", e.appId)
        assertEquals("Free To Play", e.price)
        assertNull(e.originalPrice)
        assertNull(e.discountPercent)
    }

    @Test fun skipsMalformedRows() {
        assertTrue(parse(row("123/No_Title/\"><div class=\"discount_final_price\">\$1.00</div>")).isEmpty())
        assertTrue(
            parse("<a href=\"https://store.steampowered.com/app/\"><span class=\"title\">No Id</span></a>").isEmpty(),
        )
        assertTrue(parse("<div>no results</div>").isEmpty())
    }

    @Test fun parsesConsecutiveRowsIndependently() {
        val html = row("1/Game_One/\"><span class=\"title\">Game One</span>") +
            row("2/Game_Two/\"><span class=\"title\">Game Two</span>")
        val entries = parse(html)
        assertEquals(listOf("1", "2"), entries.map { it.appId })
        assertEquals(listOf("Game One", "Game Two"), entries.map { it.title })
    }

    private fun summary(cls: String, tooltip: String) =
        "<span class=\"search_review_summary $cls\" data-tooltip-html=\"$tooltip\"></span>"

    @Test fun readsTheJapaneseTooltip() {
        assertEquals(
            StoreRating.Review("賛否両論", StoreRating.Sentiment.MIXED, 50, 13300),
            SteamChartClient.parseReviewSummary(
                summary(
                    "mixed",
                    "賛否両論&lt;br&gt;このゲームのユーザーレビュー13,300件中50%が好評です&lt;br&gt;&lt;br&gt;この製品のレビュースコアは、個人設定に基づいて…",
                ),
            ),
        )
    }

    @Test fun readsTheEnglishTooltip() {
        assertEquals(
            StoreRating.Review("Very Positive", StoreRating.Sentiment.POSITIVE, 93, 835380),
            SteamChartClient.parseReviewSummary(
                summary("positive", "Very Positive&lt;br&gt;93% of the 835,380 user reviews for this game are positive."),
            ),
        )
    }

    @Test fun noSummaryWithoutAVerdict() {
        assertNull(SteamChartClient.parseReviewSummary("<span class=\"title\">Game</span>"))
        assertNull(SteamChartClient.parseReviewSummary(summary("", "No user reviews")))
    }

    @Test fun attachesTheVerdictToTheEntry() {
        val html = row(
            "1245620/ELDEN_RING/\"><span class=\"title\">ELDEN RING</span>" +
                summary("positive", "Very Positive&lt;br&gt;93% of the 835,380 user reviews") +
                "<div class=\"discount_final_price\">\$59.99</div>",
        )
        val rating = parse(html)[0].rating as StoreRating.Review
        assertEquals("Very Positive", rating.label)
        assertEquals(93, rating.percent)
    }

    @Test fun steamLanguageDefaultsToEnglish() {
        assertEquals("japanese", SteamChartClient.steamLanguageFor("ja"))
        assertEquals("tchinese", SteamChartClient.steamLanguageFor("zht"))
        assertEquals("english", SteamChartClient.steamLanguageFor("xx"))
    }

    @Test fun entryJsonRoundTrips() {
        val entry = SteamChartEntry(
            "1", "A", "img", "\$1", "\$2", 50,
            StoreRating.Review("Mixed", StoreRating.Sentiment.MIXED, 50, 10),
        )
        assertEquals(entry, SteamChartEntry.fromJson(entry.toJson()))
        assertEquals("review", entry.toJson().getAsJsonObject("rating").get("kind").asString)
    }
}
