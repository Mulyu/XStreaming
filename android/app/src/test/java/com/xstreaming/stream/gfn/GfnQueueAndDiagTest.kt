package com.xstreaming.stream.gfn

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Same cases as queueStatus.test.ts (estimate) and sessionDiag.test.ts.
class GfnQueueAndDiagTest {
    @Test
    fun estimateFormula() {
        assertEquals(3, GfnQueue.estimateEtaMinutes(10))
        assertEquals(10, GfnQueue.estimateEtaMinutes(78))
        assertEquals(2, GfnQueue.estimateEtaMinutes(0))
    }

    @Test
    fun diagHidesIdsAndSecrets() {
        val text = GfnSessionDiag.describe(
            JsonParser.parseString(
                """{"sessionId":"abc","status":2,"gpuType":"L40","errorCode":null,"authToken":"secret",
                "iceServerConfiguration":{"iceServers":[{"credential":"x"}]},
                "finalizedStreamingFeatures":{"codec":1,"nested":{"deep":{"deeper":1}}},"list":[1,2,3]}""",
            ).asJsonObject,
        )
        assertTrue(text.contains("status=2"))
        assertTrue(text.contains("gpuType=L40"))
        assertTrue(text.contains("errorCode=null"))
        assertTrue(text.contains("finalizedStreamingFeatures={codec=1 nested={deep={…}}}"))
        assertTrue(text.contains("list=[3]"))
        assertFalse(Regex("abc|secret|credential").containsMatchIn(text))
    }

    @Test
    fun diagTruncatesLongStrings() {
        val long = "x".repeat(100)
        assertEquals(
            "note=${"x".repeat(40)}…",
            GfnSessionDiag.describe(JsonParser.parseString("""{"note":"$long"}""").asJsonObject),
        )
        assertEquals("no session object", GfnSessionDiag.describe(null))
    }
}
