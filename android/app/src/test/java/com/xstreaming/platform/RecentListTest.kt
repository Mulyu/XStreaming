package com.xstreaming.platform

import com.xstreaming.platform.launch.RecentList
import com.xstreaming.platform.launch.TitleLaunch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Same cases as src/features/launch-title/model/__tests__/recentList.test.ts. */
class RecentListTest {
    private fun game(name: String) = TitleLaunch(
        provider = TitleLaunch.PROVIDER_XCLOUD,
        titleName = name,
        iconUrl = "https://img/$name.png",
        productId = name,
    )

    private fun gfn(name: String) = TitleLaunch.gfn(appId = "9", store = "", titleName = name)

    @Test fun keyIgnoresCaseSpacingAndPunctuation() {
        assertEquals(RecentList.key("Baldur's Gate 3"), RecentList.key("BALDURS  gate-3"))
    }

    @Test fun keyKeepsNonLatinNamesDistinct() {
        assertNotEquals(RecentList.key("ペルソナ3"), RecentList.key("ペルソナ4"))
    }

    @Test fun newestLaunchFirst() {
        assertEquals(listOf("B", "A"), RecentList.push(listOf(game("A")), game("B")).map { it.titleName })
    }

    @Test fun relaunchMovesToFrontWithoutDuplicating() {
        val list = RecentList.push(listOf(game("A"), game("B"), game("C")), game("C"))
        assertEquals(listOf("C", "A", "B"), list.map { it.titleName })
    }

    @Test fun sameGameOnAnotherProviderIsSameEntry() {
        val list = RecentList.push(listOf(game("A"), game("B")), gfn("a"))
        assertEquals(2, list.size)
        assertEquals(TitleLaunch.PROVIDER_GFN, list[0].provider)
    }

    @Test fun keepsEarlierArtworkWhenRelaunchHasNone() {
        assertEquals("https://img/A.png", RecentList.push(listOf(game("A")), gfn("A"))[0].iconUrl)
    }

    @Test fun keepsAtMostTheLimit() {
        val names = (0 until RecentList.LIMIT + 2).map { "Game $it" }
        val list = names.fold(emptyList<TitleLaunch>()) { acc, name -> RecentList.push(acc, game(name)) }
        assertEquals(RecentList.LIMIT, list.size)
        assertEquals(names.drop(2).reversed(), list.map { it.titleName })
    }

    @Test fun ignoresEntryWithNoUsableName() {
        val list = listOf(game("A"))
        assertSame(list, RecentList.push(list, game("  ")))
    }

    @Test fun readsTheRnJsonShape() {
        val rn = """[{"provider":"xcloud","productId":"P","titleId":"T","xCloudTitleId":"","titleName":"Forza","iconUrl":"https://i"},""" +
            """{"provider":"gfn","gfnAppId":"1","gfnStore":"steam","titleName":"Halo","iconUrl":""},42]"""
        val list = TitleLaunch.listFromJson(rn)
        assertEquals(2, list.size)
        assertEquals("title-detail-xcloud-P", list[0].shortcutId)
        assertEquals("title-detail-gfn-1", list[1].shortcutId)
        assertEquals(list, TitleLaunch.listFromJson(TitleLaunch.listToJson(list)))
        assertEquals(emptyList<TitleLaunch>(), TitleLaunch.listFromJson("{}"))
        assertEquals(emptyList<TitleLaunch>(), TitleLaunch.listFromJson(null))
    }
}
