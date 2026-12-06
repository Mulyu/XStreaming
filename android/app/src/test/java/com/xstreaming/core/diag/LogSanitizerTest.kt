package com.xstreaming.core.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogSanitizerTest {
    @Test
    fun duplicatesReportsRepeatedKeysWithCounts() {
        val dups = LogSanitizer.duplicates(listOf("a", "b", "a", "c", "b", "a"))
        assertEquals(listOf(LogSanitizer.Duplicate("a", 3), LogSanitizer.Duplicate("b", 2)), dups)
    }

    @Test
    fun duplicatesIsEmptyForUniqueKeys() {
        assertTrue(LogSanitizer.duplicates(listOf("a", "b", "c")).isEmpty())
        assertTrue(LogSanitizer.duplicates(emptyList()).isEmpty())
    }

    @Test
    fun redactRemovesTokensAndPersonalData() {
        val text = "GET https://api.example.com/x?access_token=abc123&u=me failed. " +
            "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig user=alice mail bob@example.com " +
            "password=hunter2"
        val out = LogSanitizer.redact(text)
        for (secret in listOf("abc123", "eyJhbGci", "alice", "bob@example.com", "hunter2")) {
            assertFalse("leaked $secret in: $out", out.contains(secret))
        }
        assertTrue(out.contains("https://api.example.com/x?<redacted>"))
    }

    @Test
    fun redactKeepsOrdinaryText() {
        assertEquals("Key \"halo\" was already used", LogSanitizer.redact("Key \"halo\" was already used"))
    }

    @Test
    fun describeIncludesClassAndCapsLength() {
        val out = LogSanitizer.describe(IllegalStateException("boom"), maxChars = 40)
        assertTrue(out.startsWith("java.lang.IllegalStateException: boom"))
        assertTrue(out.endsWith("(truncated)"))
    }

    @Test
    fun redactRemovesWholeCookieHeader() {
        val out = LogSanitizer.redact("Cookie: sid=abc; refresh=xyz\nnext line")
        assertFalse(out.contains("refresh=xyz"))
        assertTrue(out.contains("next line"))
    }

    @Test
    fun redactHandlesJsonBodies() {
        val out = LogSanitizer.redact("{\"refresh_token\":\"0.ARoAopaque\",\"gamertag\":\"Player One\",\"ok\":1}")
        assertFalse(out.contains("0.ARoAopaque"))
        assertFalse(out.contains("Player"))
        assertTrue(out.contains("\"ok\":1"))
    }

    @Test
    fun redactHandlesCompoundTokenNamesAndQuotedValues() {
        val out = LogSanitizer.redact("msaToken=abc123def {\"gamertag\":\"Foo Bar\"} xstsToken: zzz999")
        for (secret in listOf("abc123def", "Foo", "Bar", "zzz999")) assertFalse("leaked $secret: $out", out.contains(secret))
    }
}
