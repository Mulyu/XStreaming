package com.xstreaming.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LeavingSoonParseTest {
    @Test fun readsIdsAndSkipsTheCollectionHeader() {
        val body = """[{"siglId":"x","title":"まもなく終了"},{"id":"9nbfgkqlmv33"},{"id":"9NFZHXPSB473"}]"""
        assertEquals(listOf("9NBFGKQLMV33", "9NFZHXPSB473"), PopularOrderClient.parseIds(body))
    }

    @Test fun anEmptyListIsNotAFailure() {
        assertEquals(emptyList<String>(), PopularOrderClient.parseIds("""[{"siglId":"x"}]"""))
        assertEquals(emptyList<String>(), PopularOrderClient.parseIds("[]"))
    }

    @Test fun aWrongShapeIsAFailure() {
        assertNull(PopularOrderClient.parseIds("""{"error":"x"}"""))
        assertNull(PopularOrderClient.parseIds("not json"))
    }
}
