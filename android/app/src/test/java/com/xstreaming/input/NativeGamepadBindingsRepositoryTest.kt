package com.xstreaming.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeGamepadBindingsRepositoryTest {
    private class MapStore(var value: Map<String, Int>? = null) : NativeGamepadMapStore {
        var writes = 0
        override fun read(): Map<String, Int>? = value
        override fun write(map: Map<String, Int>) {
            writes++
            value = map
        }
    }

    @Test
    fun noStoredMapMeansTheDefaultTable() {
        val repo = NativeGamepadBindingsRepository(MapStore())
        assertEquals(GamepadControl.A, repo.bindings.value[96])
        assertEquals(GamepadControl.NEXUS, repo.bindings.value[110])
        // "Touchpad" has no control and is not a binding.
        assertNull(repo.bindings.value[98])
        assertEquals(17, repo.bindings.value.size)
        assertEquals(19, repo.keyCodeFor(GamepadControl.DPAD_UP))
    }

    @Test
    fun bindingAKeyMovesItOffOtherButtonsAndKeepsUnknownNames() {
        val store = MapStore()
        val repo = NativeGamepadBindingsRepository(store)
        // Bind Y's key (100) to A.
        repo.setBinding(100, GamepadControl.A)
        assertEquals(GamepadControl.A, repo.bindings.value[100])
        assertNull(repo.bindings.value[96])
        val stored = store.value!!
        assertEquals(100, stored["A"])
        assertNull(stored["Y"])
        assertEquals(98, stored["Touchpad"])
        assertNull(repo.keyCodeFor(GamepadControl.Y))
    }

    @Test
    fun unbindingRemovesTheKey() {
        val store = MapStore()
        val repo = NativeGamepadBindingsRepository(store)
        repo.setBinding(96, null)
        assertNull(repo.bindings.value[96])
        assertNull(store.value!!["A"])
    }

    @Test
    fun laterDuplicateWinsLikeRnSweap() {
        val repo = NativeGamepadBindingsRepository(MapStore(linkedMapOf("A" to 50, "B" to 50, "Touchpad" to 98)))
        assertEquals(mapOf(50 to GamepadControl.B), repo.bindings.value)
    }

    @Test
    fun resetWritesTheDefaultTable() {
        val store = MapStore(mapOf("A" to 1))
        val repo = NativeGamepadBindingsRepository(store)
        repo.resetToDefaults()
        assertEquals(GamepadMapping.DEFAULT_NATIVE_MAP, store.value)
        assertEquals(GamepadControl.A, repo.bindings.value[96])
    }

    @Test
    fun reloadPicksUpOutsideWrites() {
        val store = MapStore()
        val repo = NativeGamepadBindingsRepository(store)
        store.value = mapOf("A" to 7)
        repo.reload()
        assertEquals(mapOf(7 to GamepadControl.A), repo.bindings.value)
    }

    @Test
    fun replaceAllKeepsDuplicatesAndTheRnOrderPicksTheWinner() {
        val store = MapStore()
        val repo = NativeGamepadBindingsRepository(store)
        // LT given L3's code (106), L3 left alone: RN stored LeftThumb before
        // LeftTrigger, so LT won and the edit took effect.
        val draft = linkedMapOf<String, Int>()
        for (control in GamepadMapping.GAME_MAP_ORDER) draft[GamepadMapping.nameOf(control)] = repo.keyCodeFor(control)!!
        draft["LeftTrigger"] = 106
        repo.replaceAll(draft)
        assertEquals(GamepadControl.LEFT_TRIGGER, repo.bindings.value[106])
        assertNull(repo.bindings.value[104])
        val stored = store.value!!
        assertEquals(106, stored["LeftTrigger"])
        assertEquals(106, stored["LeftThumb"])
        assertEquals(98, stored["Touchpad"])
        assertEquals(GamepadMapping.DEFAULT_NATIVE_MAP.keys.toList(), stored.keys.toList())
        // Both buttons still show their code on the map screen.
        assertEquals(106, repo.keyCodeFor(GamepadControl.LEFT_THUMB))
        // View and Menu: Menu comes first in RN's table, so View wins.
        repo.replaceAll(stored + ("Menu" to 109))
        assertEquals(GamepadControl.VIEW, repo.bindings.value[109])
    }
}
