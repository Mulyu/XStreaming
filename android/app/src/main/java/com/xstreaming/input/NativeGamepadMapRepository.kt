package com.xstreaming.input

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where the "native_gamepad_maping" setting lives: button name -> key code,
 * or null when the user never saved one (then [GamepadMapping.DEFAULT_NATIVE_MAP]
 * applies). Production wraps SettingsRepository; tests use a map.
 */
interface NativeGamepadMapStore {
    fun read(): Map<String, Int>?
    fun write(map: Map<String, Int>)
}

/**
 * [InputBindingsRepository] over the RN "native_gamepad_maping" setting, kept
 * in the stored shape (button name -> key code) so the RN app and this one
 * read the same data. Names this app does not know ("Touchpad") are kept.
 *
 * Because the contract is key code -> control (one control per key), binding
 * a key moves it off any other button that had it; RN only ever kept the
 * last of such duplicates anyway (native-stream's `sweap()`).
 */
class NativeGamepadBindingsRepository(
    private val store: NativeGamepadMapStore,
    override val keyMouse: KeyMouseBindingsRepository = InMemoryKeyMouseBindingsRepository.shared,
) : InputBindingsRepository {

    private var stored: Map<String, Int> = store.read() ?: GamepadMapping.DEFAULT_NATIVE_MAP
    private val state = MutableStateFlow(GamepadMapping.toKeyCodeBindings(stored))

    override val bindings: StateFlow<Map<Int, GamepadControl>> = state.asStateFlow()

    /** The stored button-name -> key-code map, including names without a [GamepadControl]. */
    val storedMap: Map<String, Int> get() = synchronized(this) { stored }

    @Synchronized
    override fun setBinding(keyCode: Int, control: GamepadControl?) {
        val next = LinkedHashMap(stored)
        // A key stands for one control: drop it from every known button first.
        val iterator = next.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value == keyCode && GamepadMapping.controlForName(entry.key) != null) {
                iterator.remove()
            }
        }
        if (control != null) {
            next[GamepadMapping.nameOf(control)] = keyCode
        }
        commit(next)
    }

    /** Like the RN screen's Reset + Save: the default table is written out. */
    @Synchronized
    override fun resetToDefaults() {
        commit(LinkedHashMap(GamepadMapping.DEFAULT_NATIVE_MAP))
    }

    /**
     * Stores [map] as a whole, in the RN table's key order (GAMEPAD_MAPING:
     * ..., LeftThumb, RightThumb, LeftTrigger, RightTrigger, Menu, View, ...),
     * so a key shared by two buttons goes to the same one RN picked. Names the
     * draft lacks but storage has ("Touchpad") are kept.
     */
    @Synchronized
    override fun replaceAll(map: Map<String, Int>) {
        val next = LinkedHashMap<String, Int>()
        for (name in GamepadMapping.DEFAULT_NATIVE_MAP.keys) {
            val keyCode = map[name] ?: stored[name] ?: continue
            next[name] = keyCode
        }
        for ((name, keyCode) in stored) if (name !in next && name !in map) next[name] = keyCode
        for ((name, keyCode) in map) if (name !in next) next[name] = keyCode
        commit(next)
    }

    override fun keyCodeFor(control: GamepadControl): Int? =
        synchronized(this) { stored[GamepadMapping.nameOf(control)] }

    @Synchronized
    override fun reload() {
        stored = store.read() ?: GamepadMapping.DEFAULT_NATIVE_MAP
        state.value = GamepadMapping.toKeyCodeBindings(stored)
        keyMouse.let { (it as? Reloadable)?.reload() }
    }

    private fun commit(next: Map<String, Int>) {
        store.write(next)
        stored = next
        state.value = GamepadMapping.toKeyCodeBindings(next)
    }
}

/** A repository that can re-read its backing storage. */
interface Reloadable {
    fun reload()
}
