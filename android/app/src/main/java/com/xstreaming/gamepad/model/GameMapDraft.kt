package com.xstreaming.gamepad.model

import com.xstreaming.input.GamepadControl
import com.xstreaming.input.GamepadMapping
import com.xstreaming.input.InputBindingsRepository

/**
 * The game-map screen's unsaved edits (RN NativeGameMap's local `maping`):
 * button name -> Android key code. The detail screen pops the map screen
 * when it reports a key, so the draft lives here until Save or Back.
 */
object GameMapDraft {
    private var draft: Map<String, Int>? = null

    /** The draft, starting from what is stored when there is none. */
    @Synchronized
    fun current(bindings: InputBindingsRepository): Map<String, Int> =
        draft ?: fromRepository(bindings).also { draft = it }

    @Synchronized
    fun set(button: String, keyCode: Int) {
        val base = draft ?: return
        draft = base + (button to keyCode)
    }

    @Synchronized
    fun replace(map: Map<String, Int>) {
        draft = map
    }

    @Synchronized
    fun clear() {
        draft = null
    }

    fun fromRepository(bindings: InputBindingsRepository): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (control in GamepadMapping.GAME_MAP_ORDER) {
            bindings.keyCodeFor(control)?.let { out[GamepadMapping.nameOf(control)] = it }
        }
        return out
    }

    /** The RN default table, for Reset. */
    fun defaults(): Map<String, Int> = LinkedHashMap(GamepadMapping.DEFAULT_NATIVE_MAP)

    /**
     * Writes [map] through the repository. The default table is written as a
     * whole (like RN's Reset then Save); otherwise each button's key is set,
     * which also moves a key off any other button that had it.
     */
    fun save(bindings: InputBindingsRepository, map: Map<String, Int>) {
        if (map == defaults()) {
            bindings.resetToDefaults()
            return
        }
        val current = fromRepository(bindings)
        for (control in GamepadMapping.GAME_MAP_ORDER) {
            val name = GamepadMapping.nameOf(control)
            val keyCode = map[name] ?: continue
            if (current[name] != keyCode || bindings.bindings.value[keyCode] != control) {
                bindings.setBinding(keyCode, control)
            }
        }
    }

    fun controlForName(name: String): GamepadControl? = GamepadMapping.controlForName(name)
}
