package com.xstreaming.input

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.core.data.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Port of features/physical-input/model/bindings.ts + bindingsStore.ts.
 * Stored under "user.inputBindings" as
 * `{"keys":{"51":"StickUp",...},"mouse":{"0":"RightTrigger",...}}`.
 */
object KeyMouseBindingDefaults {
    const val STORE_KEY = "user.inputBindings"

    /** Mouse buttons the editor offers (DOM numbering). */
    val MOUSE_BUTTON_IDS: List<Int> = listOf(0, 1, 2, 3, 4)

    private val STICK_NAMES: Map<StickDirection, String> = linkedMapOf(
        StickDirection.UP to "StickUp",
        StickDirection.DOWN to "StickDown",
        StickDirection.LEFT to "StickLeft",
        StickDirection.RIGHT to "StickRight",
    )
    private val STICK_BY_NAME = STICK_NAMES.entries.associate { (k, v) -> v to k }

    /** The order the RN input-mapping screen lists targets in. */
    val TARGET_ORDER: List<KeyBindingTarget> = listOf(
        KeyBindingTarget.Stick(StickDirection.UP),
        KeyBindingTarget.Stick(StickDirection.LEFT),
        KeyBindingTarget.Stick(StickDirection.DOWN),
        KeyBindingTarget.Stick(StickDirection.RIGHT),
    ) + listOf(
        GamepadControl.A, GamepadControl.B, GamepadControl.X, GamepadControl.Y,
        GamepadControl.LEFT_SHOULDER, GamepadControl.RIGHT_SHOULDER,
        GamepadControl.LEFT_TRIGGER, GamepadControl.RIGHT_TRIGGER,
        GamepadControl.LEFT_THUMB, GamepadControl.RIGHT_THUMB,
        GamepadControl.VIEW, GamepadControl.MENU, GamepadControl.NEXUS,
        GamepadControl.DPAD_UP, GamepadControl.DPAD_DOWN, GamepadControl.DPAD_LEFT, GamepadControl.DPAD_RIGHT,
    ).map { KeyBindingTarget.Button(it) }

    fun targetName(target: KeyBindingTarget): String = when (target) {
        is KeyBindingTarget.Button -> GamepadMapping.nameOf(target.control)
        is KeyBindingTarget.Stick -> STICK_NAMES.getValue(target.direction)
    }

    fun targetForName(name: String): KeyBindingTarget? =
        STICK_BY_NAME[name]?.let { KeyBindingTarget.Stick(it) }
            ?: GamepadMapping.controlForName(name)?.let { KeyBindingTarget.Button(it) }

    // Android KeyEvent.KEYCODE_* values used by the defaults.
    private const val KEY_A = 29
    private const val KEY_C = 31
    private const val KEY_D = 32
    private const val KEY_E = 33
    private const val KEY_G = 35
    private const val KEY_Q = 45
    private const val KEY_R = 46
    private const val KEY_S = 47
    private const val KEY_V = 50
    private const val KEY_W = 51
    private const val KEY_TAB = 61
    private const val KEY_SPACE = 62
    private const val KEY_ENTER = 66
    private const val KEY_ESCAPE = 111
    private const val KEY_SHIFT_LEFT = 59
    private const val KEY_SHIFT_RIGHT = 60
    private const val KEY_CTRL_LEFT = 113
    private const val KEY_UP = 19
    private const val KEY_DOWN = 20
    private const val KEY_LEFT = 21
    private const val KEY_RIGHT = 22
    private const val KEY_F1 = 131

    private fun b(c: GamepadControl) = KeyBindingTarget.Button(c)
    private fun s(d: StickDirection) = KeyBindingTarget.Stick(d)

    /** DEFAULT_BINDINGS: the FPS-style layout the app always shipped with. */
    val DEFAULT: KeyMouseBindings = KeyMouseBindings(
        keys = linkedMapOf(
            KEY_W to s(StickDirection.UP),
            KEY_S to s(StickDirection.DOWN),
            KEY_A to s(StickDirection.LEFT),
            KEY_D to s(StickDirection.RIGHT),
            KEY_SPACE to b(GamepadControl.A),
            KEY_C to b(GamepadControl.B),
            KEY_CTRL_LEFT to b(GamepadControl.B),
            KEY_E to b(GamepadControl.X),
            KEY_R to b(GamepadControl.X),
            KEY_Q to b(GamepadControl.Y),
            KEY_SHIFT_LEFT to b(GamepadControl.LEFT_THUMB),
            KEY_SHIFT_RIGHT to b(GamepadControl.LEFT_THUMB),
            KEY_V to b(GamepadControl.RIGHT_THUMB),
            KEY_G to b(GamepadControl.LEFT_SHOULDER),
            KEY_TAB to b(GamepadControl.VIEW),
            KEY_ESCAPE to b(GamepadControl.MENU),
            KEY_ENTER to b(GamepadControl.MENU),
            KEY_F1 to b(GamepadControl.NEXUS),
            KEY_UP to b(GamepadControl.DPAD_UP),
            KEY_DOWN to b(GamepadControl.DPAD_DOWN),
            KEY_LEFT to b(GamepadControl.DPAD_LEFT),
            KEY_RIGHT to b(GamepadControl.DPAD_RIGHT),
        ),
        mouse = linkedMapOf(
            0 to GamepadControl.RIGHT_TRIGGER,
            1 to GamepadControl.RIGHT_THUMB,
            2 to GamepadControl.LEFT_TRIGGER,
            3 to GamepadControl.LEFT_SHOULDER,
        ),
    )

    /**
     * sanitizeBindings: anything that isn't a known target on a valid key /
     * mouse button is dropped; unreadable JSON falls back to [DEFAULT].
     */
    fun parse(raw: String?): KeyMouseBindings {
        if (raw.isNullOrEmpty()) return DEFAULT
        val root = try {
            JsonParser.parseString(raw)
        } catch (e: Exception) {
            return DEFAULT
        }
        // JS: `typeof raw !== 'object'` -> defaults; an array is an object
        // there and simply has no keys/mouse.
        if (root != null && root.isJsonArray) return KeyMouseBindings()
        if (root == null || !root.isJsonObject) return DEFAULT
        val obj = root.asJsonObject

        val keys = LinkedHashMap<Int, KeyBindingTarget>()
        obj.objectOrNull("keys")?.entrySet()?.forEach { (k, v) ->
            val code = k.toIntegerOrNull() ?: return@forEach
            val name = v.stringOrNull() ?: return@forEach
            val target = targetForName(name) ?: return@forEach
            if (code > 0) keys[code] = target
        }
        val mouse = LinkedHashMap<Int, GamepadControl>()
        obj.objectOrNull("mouse")?.entrySet()?.forEach { (k, v) ->
            val button = k.toIntegerOrNull() ?: return@forEach
            val name = v.stringOrNull() ?: return@forEach
            val control = GamepadMapping.controlForName(name) ?: return@forEach
            if (button in MOUSE_BUTTON_IDS) mouse[button] = control
        }
        return KeyMouseBindings(keys, mouse)
    }

    /** JSON.stringify of the RN shape (integer keys come out in ascending order there). */
    fun serialize(bindings: KeyMouseBindings): String {
        val keys = JsonObject()
        bindings.keys.toSortedMap().forEach { (code, target) -> keys.addProperty(code.toString(), targetName(target)) }
        val mouse = JsonObject()
        bindings.mouse.toSortedMap().forEach { (button, control) ->
            mouse.addProperty(button.toString(), GamepadMapping.nameOf(control))
        }
        val root = JsonObject()
        root.add("keys", keys)
        root.add("mouse", mouse)
        return root.toString()
    }

    /** inputsForTarget: the keys and mouse buttons bound to one target, sorted. */
    fun inputsFor(bindings: KeyMouseBindings, target: KeyBindingTarget): Pair<List<Int>, List<Int>> {
        val keys = bindings.keys.filterValues { it == target }.keys.sorted()
        val mouse = if (target is KeyBindingTarget.Button) {
            bindings.mouse.filterValues { it == target.control }.keys.sorted()
        } else {
            emptyList()
        }
        return keys to mouse
    }

    // JS Number(k) + Number.isInteger: "51" -> 51, "5.0" -> 5, "x" -> null.
    private fun String.toIntegerOrNull(): Int? {
        toIntOrNull()?.let { return it }
        val d = toDoubleOrNull() ?: return null
        return if (d % 1.0 == 0.0 && d >= Int.MIN_VALUE && d <= Int.MAX_VALUE) d.toInt() else null
    }

    private fun JsonObject.objectOrNull(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun com.google.gson.JsonElement.stringOrNull(): String? =
        takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
}

/** [KeyMouseBindingsRepository] over "user.inputBindings" in the shared MMKV. */
class StoredKeyMouseBindingsRepository(
    private val store: KeyValueStore,
) : KeyMouseBindingsRepository, Reloadable {
    private val state = MutableStateFlow(read())
    override val bindings: StateFlow<KeyMouseBindings> = state.asStateFlow()

    private fun read(): KeyMouseBindings =
        try {
            KeyMouseBindingDefaults.parse(store.getString(KeyMouseBindingDefaults.STORE_KEY))
        } catch (e: Exception) {
            KeyMouseBindingDefaults.DEFAULT
        }

    @Synchronized
    override fun reload() {
        state.value = read()
    }

    @Synchronized
    override fun assignKey(keyCode: Int, target: KeyBindingTarget) =
        commit(state.value.copy(keys = state.value.keys + (keyCode to target)))

    @Synchronized
    override fun unbindKey(keyCode: Int) = commit(state.value.copy(keys = state.value.keys - keyCode))

    @Synchronized
    override fun assignMouse(button: Int, control: GamepadControl) =
        commit(state.value.copy(mouse = state.value.mouse + (button to control)))

    @Synchronized
    override fun unbindMouse(button: Int) = commit(state.value.copy(mouse = state.value.mouse - button))

    /** resetInputBindings: the stored value is deleted, so defaults apply again. */
    @Synchronized
    override fun resetToDefaults() {
        try {
            store.remove(KeyMouseBindingDefaults.STORE_KEY)
        } catch (_: Exception) {
        }
        state.value = KeyMouseBindingDefaults.DEFAULT
    }

    private fun commit(next: KeyMouseBindings) {
        try {
            store.putString(KeyMouseBindingDefaults.STORE_KEY, KeyMouseBindingDefaults.serialize(next))
        } catch (_: Exception) {
        }
        state.value = next
    }
}

/** Not persisted. The contract's default, and handy for previews. */
class InMemoryKeyMouseBindingsRepository(
    initial: KeyMouseBindings = KeyMouseBindingDefaults.DEFAULT,
) : KeyMouseBindingsRepository {
    private val state = MutableStateFlow(initial)
    override val bindings: StateFlow<KeyMouseBindings> = state.asStateFlow()

    override fun assignKey(keyCode: Int, target: KeyBindingTarget) {
        state.value = state.value.copy(keys = state.value.keys + (keyCode to target))
    }

    override fun unbindKey(keyCode: Int) {
        state.value = state.value.copy(keys = state.value.keys - keyCode)
    }

    override fun assignMouse(button: Int, control: GamepadControl) {
        state.value = state.value.copy(mouse = state.value.mouse + (button to control))
    }

    override fun unbindMouse(button: Int) {
        state.value = state.value.copy(mouse = state.value.mouse - button)
    }

    override fun resetToDefaults() {
        state.value = KeyMouseBindingDefaults.DEFAULT
    }

    companion object {
        val shared: InMemoryKeyMouseBindingsRepository by lazy { InMemoryKeyMouseBindingsRepository() }
    }
}
