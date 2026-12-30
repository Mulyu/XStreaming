package com.xstreaming.gamepad

import com.xstreaming.core.data.InMemoryKeyValueStore
import com.xstreaming.gamepad.model.ButtonConfig
import com.xstreaming.gamepad.model.CoverButton
import com.xstreaming.gamepad.model.GamepadProfileStore
import com.xstreaming.gamepad.model.GamepadProfileStore.Companion.DEFAULT_PROFILE
import com.xstreaming.gamepad.model.SwipeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Port of gamepadProfiles.test.ts against the same MMKV keys and JSON. */
class GamepadProfileStoreTest {
    private lateinit var kv: InMemoryKeyValueStore
    private lateinit var store: GamepadProfileStore

    @Before
    fun setUp() {
        kv = InMemoryKeyValueStore()
        store = GamepadProfileStore(kv)
    }

    private fun button(name: String, x: Double) = ButtonConfig(name = name, x = x, y = 0.0, show = true)

    /** What a saved layout reads back as: name and x of each button. */
    private fun shape(profile: String): List<Pair<String, Double>>? =
        store.layout(profile)?.map { it.name to it.x }

    @Test
    fun dropsTheOldHandMadeProfilesOnce() {
        store.saveLayout("My profile", listOf(button("A", 1.0)))
        store.setSwipeConfig("My profile", SwipeConfig(sensitivity = 5, invertY = true, activation = 4, acceleration = 0))
        kv.putString("user.gameLastProfile", "{\"g\":\"My profile\"}")

        assertEquals(DEFAULT_PROFILE, store.defaultProfile())
        assertNull(store.layout("My profile"))
        assertEquals(0, store.swipeConfig("My profile").sensitivity)
        assertNull(kv.getString("user.gameLastProfile"))

        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 2.0)))
        store.defaultProfile()
        assertEquals(listOf("A" to 2.0), shape(DEFAULT_PROFILE))
    }

    @Test
    fun aGameGetsItsOwnCopyOfTheDefaultOnFirstLaunch() {
        store.defaultProfile()
        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 10.0)))
        store.setSwipeConfig(DEFAULT_PROFILE, SwipeConfig(sensitivity = 3, invertY = false, activation = 1, acceleration = 2))
        store.setJoystickMode(DEFAULT_PROFILE, 0)
        store.saveCoverLayout(DEFAULT_PROFILE, listOf(CoverButton("LeftTrigger", "LT", 0.1, 0.1, 0.2, true)))

        val name = store.ensureGameProfile("xcloud:abc")
        assertNotEquals(DEFAULT_PROFILE, name)
        assertEquals(listOf("A" to 10.0), shape(name))
        assertEquals(3, store.swipeConfig(name).sensitivity)
        assertEquals(1, store.swipeConfig(name).activation)
        assertEquals(0, store.joystickMode(name))
        assertEquals(0.1, store.coverLayout(name)[0].x, 0.0)
    }

    @Test
    fun aGameStaysIndependentAfterwards() {
        store.defaultProfile()
        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 10.0)))
        val first = store.ensureGameProfile("gfn:1")
        val second = store.ensureGameProfile("gfn:2")

        store.saveLayout(first, listOf(button("A", 99.0)))
        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 55.0)))

        assertEquals(first, store.ensureGameProfile("gfn:1"))
        assertEquals(listOf("A" to 99.0), shape(first))
        assertEquals(listOf("A" to 10.0), shape(second))
        val third = store.ensureGameProfile("gfn:3")
        assertEquals(listOf("A" to 55.0), shape(third))
    }

    @Test
    fun aGameStaysOnTheBuiltInLayoutWhenTheDefaultWasNeverCustomized() {
        val name = store.ensureGameProfile("gfn:9")
        assertNull(store.layout(name))
        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 1.0)))
        assertEquals(name, store.ensureGameProfile("gfn:9"))
        assertNull(store.layout(name))
    }

    @Test
    fun resetsAGameToTheDefaultAsItIsNow() {
        store.defaultProfile()
        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 10.0)))
        val name = store.ensureGameProfile("gfn:1")
        store.saveLayout(name, listOf(button("A", 99.0)))
        store.setSwipeConfig(name, SwipeConfig(sensitivity = 9, invertY = true, activation = 4, acceleration = 0))

        assertEquals(name, store.resetGameProfile("gfn:1"))
        assertEquals(listOf("A" to 10.0), shape(name))
        assertEquals(0, store.swipeConfig(name).sensitivity)
    }

    @Test
    fun fallsBackToTheDefaultWithoutAGameKey() {
        assertEquals(DEFAULT_PROFILE, store.ensureGameProfile(""))
        assertEquals(DEFAULT_PROFILE, store.resetGameProfile(""))
    }

    @Test
    fun remembersTheSurfaceALayoutWasSavedOn() {
        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 1.0)), 800.0 to 400.0)
        assertEquals(800.0 to 400.0, store.layoutSurface(DEFAULT_PROFILE))
        // The layout itself keeps its stored shape.
        assertEquals(listOf("A" to 1.0), shape(DEFAULT_PROFILE))
        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 2.0)))
        assertNull(store.layoutSurface(DEFAULT_PROFILE))
    }

    @Test
    fun aGameProfileCopiesTheSurfaceWithTheLayout() {
        store.defaultProfile()
        store.saveLayout(DEFAULT_PROFILE, listOf(button("A", 10.0)), 900.0 to 450.0)
        val name = store.ensureGameProfile("game")
        assertEquals(900.0 to 450.0, store.layoutSurface(name))
    }
}
