package com.xstreaming.stream.gfn

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GfnTakeoverTest {
    private fun listing(vararg sessions: String) = GfnActiveSessions.parse(
        JsonParser.parseString("""{"requestStatus":{"statusCode":1},"sessions":[${sessions.joinToString(",")}]}""").asJsonObject,
        includeSetup = true,
    )

    private val mine = """{"sessionId":"s1","status":3,"sessionRequestData":{"appId":"1","deviceHashId":"device-A"}}"""
    private val claimedByOther = """{"sessionId":"s1","status":3,"sessionRequestData":{"appId":"1","deviceHashId":"device-B"}}"""
    private val topLevelOwner = """{"sessionId":"s1","status":3,"deviceHashId":"device-B","sessionRequestData":{"appId":"1"}}"""
    private val noOwner = """{"sessionId":"s1","status":3,"sessionRequestData":{"appId":"1"}}"""

    @Test
    fun ownerIsReadFromTheSessionRequestDataThenTheTopLevel() {
        assertEquals("device-A", listing(mine).single().ownerDeviceId)
        assertEquals("device-B", listing(topLevelOwner).single().ownerDeviceId)
        assertNull(listing(noOwner).single().ownerDeviceId)
        assertNull(listing("""{"sessionId":"s1","status":3,"sessionRequestData":{"deviceHashId":"  "}}""").single().ownerDeviceId)
    }

    @Test
    fun ownedByThisDeviceIsOurs() {
        assertEquals(GfnOwnership.OURS, GfnTakeover.ownership(listing(mine), "s1", "device-A"))
    }

    @Test
    fun claimedByAnotherDeviceIsTakenOver() {
        assertEquals(GfnOwnership.TAKEN_OVER, GfnTakeover.ownership(listing(claimedByOther), "s1", "device-A"))
        assertEquals(GfnOwnership.TAKEN_OVER, GfnTakeover.ownership(listing(topLevelOwner), "s1", "device-A"))
    }

    @Test
    fun anythingUndecidedIsUnknown() {
        // The listing failed.
        assertEquals(GfnOwnership.UNKNOWN, GfnTakeover.ownership(null, "s1", "device-A"))
        // The session is not listed (gone, or on another region base): not proof either way.
        assertEquals(GfnOwnership.UNKNOWN, GfnTakeover.ownership(listing(mine), "other", "device-A"))
        assertEquals(GfnOwnership.UNKNOWN, GfnTakeover.ownership(emptyList(), "s1", "device-A"))
        // The listing does not say who owns it.
        assertEquals(GfnOwnership.UNKNOWN, GfnTakeover.ownership(listing(noOwner), "s1", "device-A"))
    }

    @Test
    fun onlyATakeoverStopsAReconnect() {
        assertTrue(GfnTakeover.mayReconnect(GfnOwnership.OURS))
        assertTrue(GfnTakeover.mayReconnect(GfnOwnership.UNKNOWN))
        assertFalse(GfnTakeover.mayReconnect(GfnOwnership.TAKEN_OVER))
    }

    @Test
    fun deleteDecision() {
        // Ours: always freed. Taken over: never touched.
        assertTrue(GfnTakeover.shouldDelete(GfnOwnership.OURS, connectionLost = false))
        assertTrue(GfnTakeover.shouldDelete(GfnOwnership.OURS, connectionLost = true))
        assertFalse(GfnTakeover.shouldDelete(GfnOwnership.TAKEN_OVER, connectionLost = false))
        assertFalse(GfnTakeover.shouldDelete(GfnOwnership.TAKEN_OVER, connectionLost = true))
        // Unknown: deleted for a healthy stream being left, kept after a drop (it may be another device's game now).
        assertTrue(GfnTakeover.shouldDelete(GfnOwnership.UNKNOWN, connectionLost = false))
        assertFalse(GfnTakeover.shouldDelete(GfnOwnership.UNKNOWN, connectionLost = true))
    }

    @Test
    fun sessionKeysAreDescribedWithoutValues() {
        val s = JsonParser.parseString(mine).asJsonObject
        val line = GfnActiveSessions.describeSessionKeys(s)
        assertTrue(line.contains("sessionRequestData"))
        assertTrue(line.contains("deviceHashId"))
        assertFalse(line.contains("device-A"))
    }
}
