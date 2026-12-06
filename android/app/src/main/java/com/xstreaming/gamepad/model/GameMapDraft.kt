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
     * Writes [map] through the repository as a whole, like RN's Save wrote the
     * draft object into "native_gamepad_maping". The default table is written
     * as is (RN's Reset then Save).
     */
    fun save(bindings: InputBindingsRepository, map: Map<String, Int>) {
        if (map == defaults()) {
            bindings.resetToDefaults()
            return
        }
        bindings.replaceAll(map)
    }

    fun controlForName(name: String): GamepadControl? = GamepadMapping.controlForName(name)
}
