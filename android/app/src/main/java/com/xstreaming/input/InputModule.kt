package com.xstreaming.input

import com.xstreaming.app.AppContainer
import com.xstreaming.core.data.SettingsRepository
import kotlin.math.roundToInt

/** Owned by S8. Keep the `create` signature. */
object InputModule {
    fun create(container: AppContainer): InputBindingsRepository =
        NativeGamepadBindingsRepository(
            store = SettingsGamepadMapStore(container.settings),
            keyMouse = StoredKeyMouseBindingsRepository(container.keyValueStore),
        )
}

/**
 * "native_gamepad_maping" inside the shared "user.settings" blob. Re-reads the
 * blob before each read and write, since the RN app may have changed it.
 */
internal class SettingsGamepadMapStore(private val settings: SettingsRepository) : NativeGamepadMapStore {
    override fun read(): Map<String, Int>? {
        settings.reload()
        return settings.settings.value.nativeGamepadMapping?.mapValues { it.value.roundToInt() }
    }

    override fun write(map: Map<String, Int>) {
        settings.reload()
        val stored = LinkedHashMap<String, Double>()
        map.forEach { (name, keyCode) -> stored[name] = keyCode.toDouble() }
        settings.update { it.copy(nativeGamepadMapping = stored) }
    }
}
