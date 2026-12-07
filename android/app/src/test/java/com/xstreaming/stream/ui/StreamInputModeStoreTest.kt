package com.xstreaming.stream.ui

import com.xstreaming.core.data.InMemoryKeyValueStore
import com.xstreaming.core.data.KeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamInputModeStoreTest {
    @Test
    fun aGameWithNothingStoredHasNoChoice() {
        val store = StreamInputModeStore(InMemoryKeyValueStore())
        assertNull(store.get("gfn:100"))
        assertEquals(StreamInputMode.OFF, StreamInputModeStore.restore(store.get("gfn:100"), isGfn = true))
    }

    @Test
    fun choicesAreRememberedPerGameAndPerService() {
        val store = StreamInputModeStore(InMemoryKeyValueStore())
        store.put("gfn:100", StreamInputMode.TOUCH)
        store.put("gfn:200", StreamInputMode.GAMEPAD)
        store.put("xcloud:100", StreamInputMode.OFF)
        assertEquals(StreamInputMode.TOUCH, store.get("gfn:100"))
        assertEquals(StreamInputMode.GAMEPAD, store.get("gfn:200"))
        // The same id on the other service is a separate entry.
        assertEquals(StreamInputMode.OFF, store.get("xcloud:100"))
        store.put("gfn:100", StreamInputMode.MOUSE)
        assertEquals(StreamInputMode.MOUSE, store.get("gfn:100"))
        assertEquals(StreamInputMode.GAMEPAD, store.get("gfn:200"))
    }

    @Test
    fun anEmptyGameKeyStoresNothing() {
        val backing = InMemoryKeyValueStore()
        val store = StreamInputModeStore(backing)
        store.put("", StreamInputMode.TOUCH)
        assertNull(store.get(""))
        assertNull(backing.getString(StreamInputModeStore.KEY_PREFIX))
    }

    @Test
    fun anUnknownStoredValueIsIgnored() {
        val backing = InMemoryKeyValueStore()
        backing.putString(StreamInputModeStore.KEY_PREFIX + "gfn:1", "SOMETHING_OLD")
        assertNull(StreamInputModeStore(backing).get("gfn:1"))
    }

    @Test
    fun aStoreThatThrowsNeverBreaksTheStream() {
        val broken = object : KeyValueStore {
            override fun getString(key: String): String? = error("read")
            override fun putString(key: String, value: String) = error("write")
            override fun remove(key: String) = error("remove")
        }
        val store = StreamInputModeStore(broken)
        store.put("gfn:1", StreamInputMode.TOUCH)
        assertNull(store.get("gfn:1"))
    }

    @Test
    fun restoreFallsBackWhenTheModeIsNotOffered() {
        // The trackpad mouse exists on GeForce NOW only.
        assertEquals(StreamInputMode.MOUSE, StreamInputModeStore.restore(StreamInputMode.MOUSE, isGfn = true))
        assertEquals(StreamInputMode.OFF, StreamInputModeStore.restore(StreamInputMode.MOUSE, isGfn = false))
        assertEquals(StreamInputMode.TOUCH, StreamInputModeStore.restore(StreamInputMode.TOUCH, isGfn = false))
        assertEquals(StreamInputMode.GAMEPAD, StreamInputModeStore.restore(StreamInputMode.GAMEPAD, isGfn = false))
        assertEquals(StreamInputModeStore.DEFAULT_MODE, StreamInputModeStore.restore(null, isGfn = true))
    }
}
