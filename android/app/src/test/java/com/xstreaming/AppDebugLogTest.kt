package com.xstreaming

import org.junit.Assert.assertEquals
import org.junit.Test

class AppDebugLogTest {
    @Test
    fun trimFrontKeepsShortTextAsIs() {
        assertEquals("a\nb\n", AppDebugLog.trimFront("a\nb\n", 10))
    }

    @Test
    fun trimFrontStartsAtALineBoundary() {
        // The last 7 chars are "bb\ncccc"-ish; the partial first line is dropped.
        assertEquals("ccc\n", AppDebugLog.trimFront("aaaa\nbbbb\nccc\n", 7))
    }

    @Test
    fun trimFrontKeepsWholeFirstLineWhenCutIsOnTheBoundary() {
        assertEquals("bbbb\nccc\n", AppDebugLog.trimFront("aaaa\nbbbb\nccc\n", 9))
    }

    @Test
    fun trimFrontOfOneHugeLineKeepsTheTail() {
        assertEquals("x".repeat(10), AppDebugLog.trimFront("x".repeat(100), 10))
    }

    @Test
    fun trimFrontOfOneHugeLineWithTrailingNewlineKeepsTheTail() {
        assertEquals("xxxxxxxxx\n", AppDebugLog.trimFront("x".repeat(100) + "\n", 10))
    }
}
