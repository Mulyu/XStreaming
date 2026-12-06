package com.xstreaming.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from src/entities/catalog-title/api/__tests__/gfnCatalog.test.ts. */
class TitleKeyAndMergeTest {
    @Test fun lowercasesAndStripsSymbols() {
        assertEquals("overwatch", normalizeTitle("Overwatch®"))
        assertEquals("monster hunter wilds", normalizeTitle("Monster Hunter Wilds™"))
    }

    @Test fun collapsesCaseAndPunctuation() {
        assertEquals(
            normalizeTitle("MARVEL'S SPIDER MAN REMASTERED"),
            normalizeTitle("Marvel's Spider-Man: Remastered"),
        )
    }

    @Test fun keepsJapaneseOnlyTitlesDistinct() {
        val titles = listOf("オーバーウォッチ®", "モンスターハンターワイルズ", "崩壊：スターレイル", "原神", "鳴潮")
        val keys = titles.map(::normalizeTitle)
        assertEquals(titles.size, keys.toSet().size)
        keys.forEach { assertNotEquals("", it) }
    }

    @Test fun keepsDigitsNextToNonLatinScript() {
        assertEquals("サイバーパンク2077", normalizeTitle("サイバーパンク2077"))
    }

    @Test fun trimsAndCollapsesRuns() {
        assertEquals("foo bar", normalizeTitle("  Foo!!  Bar  "))
    }

    private fun base(id: String, title: String, store: String = "Steam") = GfnGame(id, title, store)
    private fun owned(id: String, title: String, store: String = "Steam") = GfnGame(id, title, store, owned = true)

    @Test fun noOwnedReturnsBaseUnchanged() {
        val list = listOf(base("1", "Game A"))
        assertSame(list, mergeOwnedGames(list, emptyList()))
    }

    @Test fun marksOwnedByIdKeepingBaseTitle() {
        val merged = mergeOwnedGames(listOf(base("101595711", "オーバーウォッチ")), listOf(owned("101595711", "オーバーウォッチ®")))
        assertEquals(1, merged.size)
        assertEquals(true, merged[0].owned)
        assertEquals("オーバーウォッチ", merged[0].title)
    }

    @Test fun keepsTwoJapaneseOwnedGamesSeparate() {
        val merged = mergeOwnedGames(
            listOf(base("101595711", "オーバーウォッチ®"), base("102851071", "モンスターハンターワイルズ")),
            listOf(owned("101595711", "オーバーウォッチ®"), owned("102851071", "モンスターハンターワイルズ")),
        )
        assertEquals(2, merged.size)
        assertTrue(merged.all { it.owned == true })
        assertEquals(2, merged.map { it.id }.toSet().size)
    }

    @Test fun appendsOwnedGameMissingFromCatalog() {
        val merged = mergeOwnedGames(listOf(base("1", "Game A")), listOf(owned("2", "モンスターハンターワイルズ")))
        assertEquals(listOf("Game A", "モンスターハンターワイルズ"), merged.map { it.title })
    }

    @Test fun doesNotMarkOtherStoresListing() {
        val merged = mergeOwnedGames(
            listOf(base("101", "Diablo IV", "Steam"), base("202", "Diablo IV", "Epic")),
            listOf(owned("101", "Diablo IV", "Steam")),
        )
        assertEquals(true, merged.first { it.store == "Steam" }.owned)
        assertNotEquals(true, merged.first { it.store == "Epic" }.owned)
    }

    @Test fun carriesSubscriptionFromOwnedEntry() {
        val merged = mergeOwnedGames(
            listOf(GfnGame("101", "Halo", "XBOX")),
            listOf(GfnGame("101", "Halo", "XBOX", owned = true, subscription = "XBOX_GAME_PASS")),
        )
        assertEquals(true, merged[0].owned)
        assertEquals("XBOX_GAME_PASS", merged[0].subscription)
    }

    @Test fun parsesCachedMapsWithNumericIds() {
        val game = GfnGame.fromMap(mapOf("id" to 101595711.0, "title" to "Halo", "store" to "XBOX", "steamAppId" to 1551360.0))
        assertEquals("101595711", game?.id)
        assertEquals("1551360", game?.steamAppId)
        assertEquals(null, game?.owned)
    }
}
