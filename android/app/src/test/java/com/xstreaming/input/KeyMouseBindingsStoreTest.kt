package com.xstreaming.input

import com.google.gson.JsonParser
import com.xstreaming.core.data.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Same cases as physical-input/model/__tests__/bindings.test.ts, plus storage round trips. */
class KeyMouseBindingsStoreTest {
    private val defaults = KeyMouseBindingDefaults.DEFAULT
    private fun b(c: GamepadControl) = KeyBindingTarget.Button(c)

    @Test
    fun assigningMovesAKeyToItsNewTarget() {
        val repo = InMemoryKeyMouseBindingsRepository()
        repo.assignKey(SPACE, b(GamepadControl.Y))
        val next = repo.bindings.value
        assertEquals(b(GamepadControl.Y), next.keys[SPACE])
        assertEquals(emptyList<Int>(), KeyMouseBindingDefaults.inputsFor(next, b(GamepadControl.A)).first)
        assertEquals(listOf(Q, SPACE), KeyMouseBindingDefaults.inputsFor(next, b(GamepadControl.Y)).first)
        assertEquals(b(GamepadControl.A), defaults.keys[SPACE])
    }

    @Test
    fun unbindsKeysAndMouseButtons() {
        val repo = InMemoryKeyMouseBindingsRepository()
        repo.unbindKey(SPACE)
        assertNull(repo.bindings.value.keys[SPACE])
        repo.assignMouse(4, GamepadControl.B)
        assertEquals(listOf(4), KeyMouseBindingDefaults.inputsFor(repo.bindings.value, b(GamepadControl.B)).second)
        repo.unbindMouse(4)
        assertNull(repo.bindings.value.mouse[4])
    }

    @Test
    fun listsTheInputsBoundToATarget() {
        assertEquals(listOf(C, CTRL_LEFT) to emptyList<Int>(), KeyMouseBindingDefaults.inputsFor(defaults, b(GamepadControl.B)))
        assertEquals(listOf(0), KeyMouseBindingDefaults.inputsFor(defaults, b(GamepadControl.RIGHT_TRIGGER)).second)
    }

    @Test
    fun junkFallsBackToDefaults() {
        assertSame(defaults, KeyMouseBindingDefaults.parse(null))
        assertSame(defaults, KeyMouseBindingDefaults.parse("null"))
        assertSame(defaults, KeyMouseBindingDefaults.parse("\"x\""))
        assertSame(defaults, KeyMouseBindingDefaults.parse("{not json"))
    }

    @Test
    fun dropsUnknownTargetsBadCodesAndStickDirectionsOnTheMouse() {
        val clean = KeyMouseBindingDefaults.parse(
            """{"keys":{"29":"A","30":"Nope","abc":"B","0":"X"},"mouse":{"0":"A","1":"StickUp","9":"B"}}""",
        )
        assertEquals(mapOf(29 to b(GamepadControl.A)), clean.keys)
        assertEquals(mapOf(0 to GamepadControl.A), clean.mouse)
    }

    @Test
    fun serializesInTheRnShape() {
        val json = KeyMouseBindingDefaults.serialize(
            KeyMouseBindings(
                keys = mapOf(62 to b(GamepadControl.A), 51 to KeyBindingTarget.Stick(StickDirection.UP)),
                mouse = mapOf(0 to GamepadControl.RIGHT_TRIGGER),
            ),
        )
        assertEquals("""{"keys":{"51":"StickUp","62":"A"},"mouse":{"0":"RightTrigger"}}""", json)
        assertEquals(defaults, KeyMouseBindingDefaults.parse(KeyMouseBindingDefaults.serialize(defaults)))
    }

    @Test
    fun storedRepositoryWritesThroughAndResetDeletesTheKey() {
        val kv = InMemoryKeyValueStore()
        val repo = StoredKeyMouseBindingsRepository(kv)
        assertEquals(defaults, repo.bindings.value)
        repo.assignKey(SPACE, b(GamepadControl.Y))
        val stored = JsonParser.parseString(kv.getString("user.inputBindings")).asJsonObject
        assertEquals("Y", stored.getAsJsonObject("keys").get("62").asString)
        assertEquals(b(GamepadControl.Y), StoredKeyMouseBindingsRepository(kv).bindings.value.keys[SPACE])
        repo.resetToDefaults()
        assertNull(kv.getString("user.inputBindings"))
        assertEquals(defaults, repo.bindings.value)
    }

    @Test
    fun keyLabels() {
        assertEquals("A", KeyLabels.label(29))
        assertEquals("Z", KeyLabels.label(54))
        assertEquals("0", KeyLabels.label(7))
        assertEquals("F1", KeyLabels.label(131))
        assertEquals("Space", KeyLabels.label(62))
        assertEquals("#9999", KeyLabels.label(9999))
    }

    private companion object {
        const val SPACE = 62
        const val Q = 45
        const val C = 31
        const val CTRL_LEFT = 113
    }
}
